package com.unswsoc.backend.renewal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipIssuanceAttempt;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipIssuanceAttemptRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.service.MembershipInitialIssuanceService;
import com.unswsoc.backend.vc.MembershipCredentialOffer;
import com.unswsoc.backend.vc.MembershipIssuanceRequest;
import com.unswsoc.backend.vc.MembershipIssuanceResult;
import com.unswsoc.backend.vc.MembershipIssuanceStatus;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.MembershipHistory;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Committed PostgreSQL state and independent transactions exercise rotation, retries and concurrent doors. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({MembershipRenewalTransactions.class, MembershipRenewalService.class, MembershipInitialIssuanceService.class, MembershipHistory.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MembershipRenewalTests {
    private static final Instant NOW = Instant.parse("2026-11-04T04:00:00Z");
    private static final String SUCCESSOR = "s".repeat(22);

    @TestConfiguration
    static class Configuration {
        @Bean
        @Primary
        MutableClock clock() {
            return new MutableClock();
        }

        @Bean
        FakeProvider membershipRenewalProvider() {
            return new FakeProvider();
        }
    }

    @Autowired private MembershipRenewalService service;
    @Autowired private MembershipRenewalRepository renewals;
    @Autowired private MembershipRepository memberships;
    @Autowired private MembershipApplicationRepository applications;
    @Autowired private MembershipIssuanceJobRepository issuanceJobs;
    @Autowired private MembershipIssuanceAttemptRepository issuanceAttempts;
    @Autowired private SocietyRepository societies;
    @Autowired private UserRepository users;
    @Autowired private RoleRepository roles;
    @Autowired private RoleAssignmentRepository assignments;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private MutableClock clock;
    @Autowired private FakeProvider provider;
    private User member;
    private User executive;
    private Society society;
    private Membership membership;
    private Membership executiveMembership;
    private UUID initialApplicationId;
    private UUID initialJobId;
    private UUID initialAttemptId;

    @BeforeEach
    void committedCurrentMember() {
        clock.now.set(NOW);
        provider.reset();
        initialApplicationId = null;
        initialJobId = null;
        initialAttemptId = null;
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            member = users.save(new User("Renewing Member", UUID.randomUUID() + "@renewal.test", UserStatus.ACTIVE));
            executive = users.save(new User("Renewal Executive", UUID.randomUUID() + "@renewal.test", UserStatus.ACTIVE));
            society = societies.save(new Society("renewal-" + UUID.randomUUID(), "Renewal Club", "About", SocietyStatus.APPROVED));
            Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
            assignments.save(new RoleAssignment(executive, role, society, "President"));
            membership = memberships.save(new Membership(member, society, MembershipStatus.ACTIVE,
                    NOW.minusSeconds(100 * 86_400), NOW.plusSeconds(10 * 86_400)));
            executiveMembership = memberships.save(new Membership(executive, society, MembershipStatus.ACTIVE,
                    NOW.minusSeconds(200 * 86_400), NOW.plusSeconds(100 * 86_400)));
        });
    }

    @AfterEach
    void removeOnlyOwnedFixtures() {
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            if (initialAttemptId != null) {
                issuanceAttempts.deleteById(initialAttemptId);
                issuanceAttempts.flush();
                issuanceJobs.deleteById(initialJobId);
                issuanceJobs.flush();
                applications.deleteById(initialApplicationId);
                applications.flush();
            }
            renewals.deleteAll(renewals.findAllByMembershipIdOrderByRequestedAtDesc(membership.getId()));
            memberships.deleteAll(List.of(membership, executiveMembership));
            assignments.deleteAll(assignments.findAllByUserId(executive.getId()));
            societies.delete(society);
            users.deleteAll(List.of(member, executive));
        });
    }

    @Test
    void windowOpeningIsInclusiveAndExpiryIsExclusive() {
        Instant opens = membership.getExpiresAt().minusSeconds(30 * 86_400);
        clock.now.set(opens.minusNanos(1));
        assertThat(service.eligibility(member.getId(), society.getId()).reasonCode()).isEqualTo("OUTSIDE_RENEWAL_WINDOW");
        clock.now.set(opens);
        assertThat(service.eligibility(member.getId(), society.getId()).eligible()).isTrue();
        clock.now.set(membership.getExpiresAt());
        assertThat(service.eligibility(member.getId(), society.getId()).reasonCode()).isEqualTo("MEMBERSHIP_EXPIRED");
        assertThatThrownBy(() -> service.request(member.getId(), society.getId())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void approvalAndOfferDoNotActivateUntilConfirmedRetirementThenOldReferenceIsRejected() {
        UUID original = membership.getId();
        Instant originalJoined = membership.getJoinedAt();
        Instant originalExpiry = membership.getExpiresAt();
        RenewalResponse request = service.request(member.getId(), society.getId());
        assertThat(request.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(service.offer(member.getId(), society.getId(), request.renewalId()).status()).isEqualTo("PENDING_APPROVAL");
        assertThat(provider.operations).isEmpty();
        assertThat(service.pending(executive.getId(), society.getId())).hasSize(1);
        service.approve(executive.getId(), society.getId(), request.renewalId());
        RenewalResponse offer = service.offer(member.getId(), society.getId(), request.renewalId());
        assertThat(offer.status()).isEqualTo("OFFERED");
        assertThat(current().getExpiresAt()).isEqualTo(originalExpiry);
        assertThat(current().getEffectiveCredentialReference()).isEqualTo(original);
        assertThat(service.result(member.getId(), society.getId(), request.renewalId()).status()).isEqualTo("OFFERED");
        RenewalResponse completed = service.simulate(member.getId(), society.getId(), request.renewalId(), true);
        assertThat(completed.status()).isEqualTo("ISSUED");
        assertThat(completed.walletUri()).isNull();
        Membership activated = current();
        assertThat(activated.getJoinedAt()).isEqualTo(originalJoined);
        assertThat(activated.getExpiresAt()).isEqualTo(NOW.plusSeconds(31_536_000));
        assertThat(activated.getCredentialGeneration()).isEqualTo(1);
        assertThat(activated.getCurrentIssuanceId()).isEqualTo(SUCCESSOR);
        assertThat(memberships.findByEffectiveCredentialReference(original)).isEmpty();
        assertThat(memberships.findByEffectiveCredentialReference(activated.getEffectiveCredentialReference()))
                .map(Membership::getId).contains(membership.getId());
    }

    @Test
    void failedCeremonyKeepsTheOldCredentialAndPermitsANewDeliberateRequest() {
        RenewalResponse offer = approvedOffer();
        assertThat(service.simulate(member.getId(), society.getId(), offer.renewalId(), false).status()).isEqualTo("FAILED");
        assertThat(current().getCredentialGeneration()).isZero();
        assertThat(current().getExpiresAt()).isEqualTo(membership.getExpiresAt());
        RenewalResponse next = service.request(member.getId(), society.getId());
        assertThat(next.renewalId()).isNotEqualTo(offer.renewalId());
        assertThat(service.request(member.getId(), society.getId()).renewalId()).isEqualTo(next.renewalId());
        assertThat(service.eligibility(member.getId(), society.getId()).renewal().renewalId()).isEqualTo(next.renewalId());
    }

    @Test
    void approvalPolicyChangesRequeueUnreviewedOffersAndDoNotBypassTheQueue() {
        service.policy(executive.getId(), society.getId(), new RenewalPolicy(true, 30, false));
        RenewalResponse request = service.request(member.getId(), society.getId());
        assertThat(request.status()).isEqualTo("APPROVED");
        service.offer(member.getId(), society.getId(), request.renewalId());
        service.policy(executive.getId(), society.getId(), new RenewalPolicy(true, 30, true));
        assertThat(service.pending(executive.getId(), society.getId())).singleElement().satisfies(value -> {
            assertThat(value.status()).isEqualTo("PENDING_APPROVAL");
            assertThat(value.walletUri()).isNull();
            assertThat(value.offerExpiresAt()).isNull();
        });
        assertThat(service.result(member.getId(), society.getId(), request.renewalId()).status()).isEqualTo("PENDING_APPROVAL");
        assertThat(current().getCredentialGeneration()).isZero();
        service.approve(executive.getId(), society.getId(), request.renewalId());
        assertThat(service.simulate(member.getId(), society.getId(), request.renewalId(), true).status()).isEqualTo("ISSUED");
    }

    @Test
    void nativeResponseLossReplaysTheExactPrivateKeyAndBody() {
        RenewalResponse request = service.request(member.getId(), society.getId());
        service.approve(executive.getId(), society.getId(), request.renewalId());
        provider.loseFirstResponse = true;
        assertThat(service.offer(member.getId(), society.getId(), request.renewalId()).status()).isEqualTo("UNAVAILABLE");
        var original = provider.operations.values().iterator().next();
        assertThat(service.offer(member.getId(), society.getId(), request.renewalId()).status()).isEqualTo("OFFERED");
        assertThat(provider.operations).hasSize(1);
        assertThat(provider.operations.values().iterator().next()).isEqualTo(original);
        assertThat(original.idempotencyKey()).hasSize(43);
    }

    @Test
    void revocationDuringRemoteCreationNeverExposesAWalletHandoff() {
        RenewalResponse request = service.request(member.getId(), society.getId());
        service.approve(executive.getId(), society.getId(), request.renewalId());
        provider.beforeCreate = () -> jdbc.update("update memberships set status='REVOKED' where id=?", membership.getId());
        RenewalResponse result = service.offer(member.getId(), society.getId(), request.renewalId());
        assertThat(result.status()).isEqualTo("FAILED");
        assertThat(result.walletUri()).isNull();
        assertThat(current().getCredentialGeneration()).isZero();
    }

    @Test
    void disablingRenewalDuringRemoteCreationWithholdsThePersistedHandoffUntilPolicyIsRestored() {
        RenewalResponse request = service.request(member.getId(), society.getId());
        service.approve(executive.getId(), society.getId(), request.renewalId());
        provider.beforeCreate = () -> jdbc.update("update societies set renewal_enabled=false where id=?", society.getId());
        RenewalResponse result = service.offer(member.getId(), society.getId(), request.renewalId());
        assertThat(result.status()).isEqualTo("UNAVAILABLE");
        assertThat(result.walletUri()).isNull();
        assertThat(service.mine(member.getId())).singleElement().satisfies(value -> assertThat(value.walletUri()).isNull());
        service.policy(executive.getId(), society.getId(), new RenewalPolicy(true, 30, true));
        provider.beforeCreate = null;
        assertThat(service.offer(member.getId(), society.getId(), request.renewalId()).status()).isEqualTo("OFFERED");
        assertThat(provider.operations).hasSize(1);
    }

    @Test
    void lateObservationKeepsContinuityForAnAuthorizedReplacementWhoseValidityOverlapsTheOldTerm() {
        RenewalResponse offer = approvedOffer();
        String providerId = provider.operations.keySet().iterator().next().toString();
        provider.complete(providerId, true);
        assertThat(provider.operations.values().iterator().next().validFrom()).isBefore(membership.getExpiresAt());
        clock.now.set(membership.getExpiresAt().plusSeconds(1));
        jdbc.update("update memberships set status='EXPIRED' where id=?", membership.getId());
        assertThat(service.result(member.getId(), society.getId(), offer.renewalId()).status()).isEqualTo("ISSUED");
        assertThat(current().getJoinedAt()).isEqualTo(membership.getJoinedAt());
        assertThat(current().getStatus()).isEqualTo(MembershipStatus.ACTIVE);
    }

    @Test
    void invalidOrRevokedSourceNeverActivatesEvenAfterProviderCompletion() {
        RenewalResponse offer = approvedOffer();
        provider.retired = false;
        provider.complete(provider.operations.keySet().iterator().next().toString(), true);
        assertThat(service.result(member.getId(), society.getId(), offer.renewalId()).status()).isEqualTo("UNAVAILABLE");
        assertThat(current().getCredentialGeneration()).isZero();
        provider.retired = true;
        provider.beforePoll = () -> jdbc.update("update memberships set status='REVOKED' where id=?", membership.getId());
        assertThat(service.result(member.getId(), society.getId(), offer.renewalId()).status()).isEqualTo("FAILED");
        assertThat(current().getCredentialGeneration()).isZero();
        assertThat(current().getExpiresAt()).isEqualTo(membership.getExpiresAt());
    }

    @Test
    void transientActivationConstraintFailureRollsBackTheEntireRotationAndCanBeRetried() {
        RenewalResponse offer = approvedOffer();
        jdbc.update("update memberships set current_issuance_id=? where id=?", SUCCESSOR, executiveMembership.getId());
        assertThat(service.simulate(member.getId(), society.getId(), offer.renewalId(), true).status()).isEqualTo("UNAVAILABLE");
        assertThat(current().getCredentialGeneration()).isZero();
        assertThat(current().getCredentialReference()).isNull();
        assertThat(renewals.findById(offer.renewalId()).orElseThrow().getStatus()).isEqualTo(RenewalStatus.OFFERED);
        jdbc.update("update memberships set current_issuance_id=null where id=?", executiveMembership.getId());
        assertThat(service.result(member.getId(), society.getId(), offer.renewalId()).status()).isEqualTo("ISSUED");
        assertThat(current().getCredentialGeneration()).isEqualTo(1);
    }

    @Test
    void independentRequestsAndRepeatedResultsCommitOnlyOneRenewalAndGeneration() throws Exception {
        CountDownLatch start = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return service.request(member.getId(), society.getId());
            });
            var second = workers.submit(() -> {
                assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
                return service.request(member.getId(), society.getId());
            });
            start.countDown();
            RenewalResponse requested = first.get(10, TimeUnit.SECONDS);
            assertThat(second.get(10, TimeUnit.SECONDS).renewalId()).isEqualTo(requested.renewalId());
            service.approve(executive.getId(), society.getId(), requested.renewalId());
            service.offer(member.getId(), society.getId(), requested.renewalId());
            provider.complete(provider.operations.keySet().iterator().next().toString(), true);
            var resultOne = workers.submit(() -> service.result(member.getId(), society.getId(), requested.renewalId()));
            var resultTwo = workers.submit(() -> service.result(member.getId(), society.getId(), requested.renewalId()));
            assertThat(resultOne.get(10, TimeUnit.SECONDS).status()).isEqualTo("ISSUED");
            assertThat(resultTwo.get(10, TimeUnit.SECONDS).status()).isEqualTo("ISSUED");
        }
        assertThat(renewals.findAllByMembershipIdOrderByRequestedAtDesc(membership.getId())).hasSize(1);
        assertThat(current().getCredentialGeneration()).isEqualTo(1);
    }

    @Test
    void realLegacyProvenanceAndForeignOwnerCannotBeProvidedThroughTheClient() {
        provider.simulated = false;
        assertThat(service.eligibility(member.getId(), society.getId()).reasonCode()).isEqualTo("INITIAL_CREDENTIAL_NOT_LINKED");
        assertThatThrownBy(() -> service.request(member.getId(), society.getId())).isInstanceOf(ResponseStatusException.class);
        provider.simulated = true;
        RenewalResponse request = service.request(member.getId(), society.getId());
        assertThatThrownBy(() -> service.offer(executive.getId(), society.getId(), request.renewalId()))
                .isInstanceOf(ResponseStatusException.class);
        assertThatThrownBy(() -> service.pending(member.getId(), society.getId())).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void realRenewalBindsTheConfirmedCurrentTermReceiptAndNeverReusesItAfterRejoining() {
        provider.simulated = false;
        String initialIssuanceId = "i".repeat(22);
        Instant confirmedAt = NOW.minusSeconds(86_400);
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            Membership source = memberships.findLockedById(membership.getId()).orElseThrow();
            var application = applications.saveAndFlush(new MembershipApplication(member, society,
                    ApplicationStatus.APPROVED, source.getJoinedAt(), source.getJoinedAt(), executive));
            var job = issuanceJobs.saveAndFlush(new MembershipIssuanceJob(application, source, source.getJoinedAt()));
            var request = new MembershipIssuanceRequest(UUID.randomUUID(), source.getEffectiveCredentialReference(),
                    society.getId(), "membership-definition", "t".repeat(43), source.getJoinedAt(),
                    source.getExpiresAt(), NOW.plusSeconds(600));
            var attempt = new MembershipIssuanceAttempt(job.getId(), 1, request, false, confirmedAt,
                    source.getJoinedAt(), source.getExpiresAt());
            attempt.offered(new MembershipCredentialOffer(initialIssuanceId,
                    URI.create("https://wallet.example.test/offer"), request.offerExpiresAt(), false));
            attempt.apply(new MembershipIssuanceResult(MembershipIssuanceStatus.ISSUED,
                    URI.create("urn:test:confirmed-membership"), null, false), confirmedAt);
            issuanceAttempts.saveAndFlush(attempt);
            initialApplicationId = application.getId();
            initialJobId = job.getId();
            initialAttemptId = attempt.getId();
        });

        assertThat(service.eligibility(member.getId(), society.getId()).eligible()).isTrue();
        assertThat(current().getCurrentIssuanceId()).isNull();
        RenewalResponse offer = approvedOffer();
        assertThat(current().getCurrentIssuanceId()).isEqualTo(initialIssuanceId);
        assertThat(current().getCredentialActivatedAt()).isEqualTo(confirmedAt);
        assertThat(provider.operations.values()).singleElement()
                .extracting(MembershipRenewalProvider.Dispatch::predecessorIssuanceId).isEqualTo(initialIssuanceId);
        provider.complete(offer.renewalId().toString(), true);
        assertThat(service.result(member.getId(), society.getId(), offer.renewalId()).status()).isEqualTo("ISSUED");
        assertThat(current().getCurrentIssuanceId()).isEqualTo(SUCCESSOR);

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> memberships.findLockedById(membership.getId())
                .orElseThrow().renew(NOW.minusSeconds(1), NOW.plusSeconds(20 * 86_400)));
        assertThat(service.eligibility(member.getId(), society.getId()).reasonCode()).isEqualTo("INITIAL_CREDENTIAL_NOT_LINKED");
        assertThat(current().getCurrentIssuanceId()).isNull();
        assertThatThrownBy(() -> service.request(member.getId(), society.getId())).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    void rejoiningAfterRotationNeverReactivatesTheFirstCredentialOrItsIssuerProvenance() {
        RenewalResponse offer = approvedOffer();
        service.simulate(member.getId(), society.getId(), offer.renewalId(), true);
        UUID previous = current().getEffectiveCredentialReference();
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> memberships.findById(membership.getId())
                .orElseThrow().renew(NOW.plusSeconds(20), NOW.plusSeconds(40)));
        Membership rejoined = current();
        assertThat(rejoined.getEffectiveCredentialReference()).isNotEqualTo(membership.getId()).isNotEqualTo(previous);
        assertThat(rejoined.getCurrentIssuanceId()).isNull();
        assertThat(rejoined.getCredentialGeneration()).isEqualTo(2);
    }

    private RenewalResponse approvedOffer() {
        RenewalResponse request = service.request(member.getId(), society.getId());
        service.approve(executive.getId(), society.getId(), request.renewalId());
        return service.offer(member.getId(), society.getId(), request.renewalId());
    }

    private Membership current() {
        return memberships.findById(membership.getId()).orElseThrow();
    }

    static class MutableClock extends Clock {
        private final AtomicReference<Instant> now = new AtomicReference<>(NOW);

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now.get();
        }
    }

    static class FakeProvider implements MembershipRenewalProvider {
        private final Map<UUID, Dispatch> operations = new ConcurrentHashMap<>();
        private final Map<String, Status> statuses = new ConcurrentHashMap<>();
        private volatile boolean simulated;
        private volatile boolean retired;
        private volatile boolean loseFirstResponse;
        private Runnable beforePoll;
        private Runnable beforeCreate;

        void reset() {
            operations.clear();
            statuses.clear();
            simulated = true;
            retired = true;
            loseFirstResponse = false;
            beforePoll = null;
            beforeCreate = null;
        }

        @Override
        public boolean simulated() {
            return simulated;
        }

        @Override
        public boolean available() {
            return true;
        }

        @Override
        public String configurationFingerprint() {
            return "test-renewal-configuration";
        }

        @Override
        public Handoff create(Dispatch dispatch) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            Dispatch existing = operations.putIfAbsent(dispatch.operationId(), dispatch);
            if (existing != null) {
                assertThat(dispatch).isEqualTo(existing);
            }
            String id = dispatch.operationId().toString();
            statuses.putIfAbsent(id, Status.PENDING);
            if (loseFirstResponse) {
                loseFirstResponse = false;
                throw new UnavailableException("RESPONSE_LOST", true);
            }
            if (beforeCreate != null) {
                beforeCreate.run();
            }
            return new Handoff(id, URI.create("unswsoc-simulated-renewal:" + id), dispatch.offerExpiresAt(), simulated);
        }

        @Override
        public Receipt poll(Dispatch dispatch, String providerRenewalId) {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            if (beforePoll != null) {
                beforePoll.run();
            }
            Status status = statuses.get(providerRenewalId);
            return new Receipt(status, status == Status.COMPLETED ? SUCCESSOR : null,
                    status == Status.COMPLETED && retired, simulated, null);
        }

        @Override
        public void complete(String providerRenewalId, boolean successful) {
            statuses.put(providerRenewalId, successful ? Status.COMPLETED : Status.FAILED);
        }
    }
}
