package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoMoreInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MembershipProofCurrentStateTest {
    @Autowired private MembershipRepository memberships;
    @Autowired private RoleAssignmentRepository roles;
    @Autowired private SocietyRepository societies;
    @Autowired private UserRepository users;
    @Autowired private EntityManager entities;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
    private final List<Fixture> fixtures = new ArrayList<>();
    private boolean roleCreated;

    @Test
    void renewedCredentialReplacesTheOldReferenceInExistingMembershipChecks() {
        Fixture fixture = fixture();
        UUID replacement = UUID.randomUUID();
        write().executeWithoutResult(ignored -> {
            Membership member = memberships.findById(fixture.membership()).orElseThrow();
            member.activateRenewal(CredWorksMembershipProofClientTest.NOW.plusSeconds(31_536_000), replacement,
                    "renewed-issuance", CredWorksMembershipProofClientTest.NOW);
            memberships.saveAndFlush(member);
        });

        assertThat(checkCredential(fixture, fixture.membership()).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        assertThat(checkCredential(fixture, replacement).status()).isEqualTo(MembershipProofResult.Status.VERIFIED);
        verify(checkLog).record(CredentialCheckAction.MEMBERSHIP_ELIGIBILITY, CredentialCheckResult.REFUSED,
                "SOCIETY_MISMATCH", fixture.owner(), fixture.society(), null);
        verify(checkLog).record(CredentialCheckAction.MEMBERSHIP_ELIGIBILITY, CredentialCheckResult.PASSED,
                CredentialCheckLog.VERIFIED, fixture.owner(), fixture.society(), null);
        verifyNoMoreInteractions(checkLog);
    }

    private MembershipProofResult checkCredential(Fixture fixture, UUID credentialReference) {
        var store = mock(RedisMembershipProofStore.class);
        var provider = mock(CredWorksMembershipProofClient.class);
        var claim = CredWorksMembershipProofClientTest.claim();
        String request = CredWorksMembershipProofClientTest.REQUEST;
        when(store.claim(eq(fixture.owner()), eq(fixture.society()), eq(request), any(), any())).thenReturn(claim);
        when(store.release(eq(fixture.owner()), eq(fixture.society()), eq(request), any(), any(), anyBoolean()))
                .thenReturn(true);
        when(provider.result(request, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.VERIFIED, null, credentialReference, fixture.society(),
                BigDecimal.valueOf(CredWorksMembershipProofClientTest.NOW.plusSeconds(60).getEpochSecond())));
        var service = new MembershipProofService(CredWorksMembershipProofClientTest.CONFIG, store, provider, memberships,
                new AccessPolicy(roles), societies, users, checkLog,
                Clock.fixed(CredWorksMembershipProofClientTest.NOW, ZoneOffset.UTC));
        return new TransactionTemplate(transactions).execute(ignored -> service.result(fixture.owner(), fixture.society(), request));
    }

    @Test
    void providerSuccessCannotReuseAuthorityOrMembershipStateCachedBeforeTheCall() {
        var changes = List.of(
                new Change("current state", fixture -> { }),
                new Change("society suspension", fixture -> jdbc.update("update societies set status = 'SUSPENDED' where id = ?", fixture.society())),
                new Change("holder suspension", fixture -> jdbc.update("update users set status = 'SUSPENDED' where id = ?", fixture.holder())),
                new Change("membership revocation", fixture -> jdbc.update("update memberships set status = 'REVOKED' where id = ?", fixture.membership())),
                new Change("requester suspension", fixture -> jdbc.update("update users set status = 'SUSPENDED' where id = ?", fixture.owner())),
                new Change("executive role removal", fixture -> jdbc.update("delete from role_assignments where user_id = ?", fixture.owner())));
        for (int index = 0; index < changes.size(); index++) {
            Change change = changes.get(index);
            Fixture fixture = fixture();
            var store = mock(RedisMembershipProofStore.class);
            var provider = mock(CredWorksMembershipProofClient.class);
            var claim = CredWorksMembershipProofClientTest.claim();
            String request = CredWorksMembershipProofClientTest.REQUEST;
            when(store.claim(eq(fixture.owner()), eq(fixture.society()), eq(request), any(), any())).thenReturn(claim);
            when(store.release(eq(fixture.owner()), eq(fixture.society()), eq(request), eq(claim.fence()), any(), anyBoolean()))
                    .thenReturn(true);
            when(provider.result(request, claim)).thenAnswer(ignored -> {
                write().executeWithoutResult(transaction -> change.apply().accept(fixture));
                return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null,
                        fixture.membership(), fixture.society(), BigDecimal.valueOf(CredWorksMembershipProofClientTest.NOW.plusSeconds(60).getEpochSecond()));
            });
            var service = new MembershipProofService(CredWorksMembershipProofClientTest.CONFIG, store, provider, memberships,
                    new AccessPolicy(roles), societies, users, checkLog,
                    Clock.fixed(CredWorksMembershipProofClientTest.NOW, ZoneOffset.UTC));
            var read = new TransactionTemplate(transactions);
            read.setReadOnly(true);
            read.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
            var expected = index == 0 ? MembershipProofResult.Status.VERIFIED : MembershipProofResult.Status.REFUSED;
            read.executeWithoutResult(ignored -> {
                var cachedSociety = societies.findById(fixture.society()).orElseThrow();
                var cachedOwner = users.findById(fixture.owner()).orElseThrow();
                var cachedHolder = users.findById(fixture.holder()).orElseThrow();
                var cachedMembership = memberships.findById(fixture.membership()).orElseThrow();
                var result = service.result(fixture.owner(), fixture.society(), request);
                // The committed update must be seen even though all these managed entities stay unchanged.
                assertThat(cachedSociety.getStatus()).isEqualTo(SocietyStatus.APPROVED);
                assertThat(cachedOwner.getStatus()).isEqualTo(UserStatus.ACTIVE);
                assertThat(cachedHolder.getStatus()).isEqualTo(UserStatus.ACTIVE);
                assertThat(cachedMembership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
                assertThat(result.status()).as(change.name()).isEqualTo(expected);
                if (expected == MembershipProofResult.Status.REFUSED) {
                    assertThat(result.reasonCode()).isEqualTo("MEMBERSHIP_NOT_CURRENT");
                    assertThat(result.verifiedAt()).isNull();
                }
            });
        }
    }

    private Fixture fixture() {
        Fixture fixture = write().execute(ignored -> {
            roleCreated |= jdbc.update("insert into roles (name) values ('EXECUTIVE') on conflict do nothing") > 0;
            var owner = users.save(new User("Executive", UUID.randomUUID() + "@test.invalid", UserStatus.ACTIVE));
            var holder = users.save(new User("Holder", UUID.randomUUID() + "@test.invalid", UserStatus.ACTIVE));
            var society = societies.save(new Society("proof-" + UUID.randomUUID(), "Proof Club", "", SocietyStatus.APPROVED));
            roles.save(new RoleAssignment(owner, entities.getReference(Role.class, RoleName.EXECUTIVE), society));
            var member = memberships.save(new Membership(holder, society, MembershipStatus.ACTIVE,
                    CredWorksMembershipProofClientTest.NOW.minusSeconds(60), CredWorksMembershipProofClientTest.NOW.plusSeconds(60)));
            return new Fixture(owner.getId(), holder.getId(), society.getId(), member.getId());
        });
        fixtures.add(fixture);
        return fixture;
    }

    @AfterEach
    void removeCommittedFixtures() {
        write().executeWithoutResult(ignored -> {
            for (Fixture fixture : fixtures) {
                jdbc.update("delete from role_assignments where user_id = ?", fixture.owner());
                jdbc.update("delete from memberships where id = ?", fixture.membership());
                jdbc.update("delete from societies where id = ?", fixture.society());
                jdbc.update("delete from users where id in (?, ?)", fixture.owner(), fixture.holder());
            }
            if (roleCreated) {
                jdbc.update("delete from roles where name = 'EXECUTIVE'");
            }
        });
    }

    private TransactionTemplate write() {
        var transaction = new TransactionTemplate(transactions);
        transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        return transaction;
    }

    private record Fixture(UUID owner, UUID holder, UUID society, UUID membership) { }
    private record Change(String name, Consumer<Fixture> apply) { }
}
