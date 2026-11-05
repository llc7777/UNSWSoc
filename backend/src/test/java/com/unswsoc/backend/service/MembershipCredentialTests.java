package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import com.unswsoc.backend.config.AuthenticatedWallet;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipIssuanceAttempt;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipIssuanceAttemptRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedMembershipCredentialIssuer;
import com.unswsoc.backend.vc.MembershipCredentialIssuer;
import com.unswsoc.backend.vc.MembershipCredentialOffer;
import com.unswsoc.backend.vc.MembershipIssuanceRequest;
import com.unswsoc.backend.vc.MembershipIssuanceResult;
import com.unswsoc.backend.vc.MembershipIssuanceStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({MembershipCredentialService.class, MembershipIssuanceEligibilityService.class, MembershipCredentialTests.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class MembershipCredentialTests {
	static final Instant NOW = Instant.parse("2026-10-30T00:00:00Z");
	static class MutableClock extends Clock {
		Instant now = NOW;
		@Override public ZoneId getZone() { return ZoneOffset.UTC; }
		@Override public Clock withZone(ZoneId zone) { return this; }
		@Override public Instant instant() { return now; }
	}
	@TestConfiguration
	static class Config {
		@Bean MutableClock clock() { return new MutableClock(); }
		@Bean SimulatedMembershipCredentialIssuer issuer(MutableClock clock) {
			return new SimulatedMembershipCredentialIssuer(clock);
		}
	}
	@Autowired MembershipCredentialService service;
	@Autowired MembershipIssuanceJobRepository jobs;
	@Autowired MembershipIssuanceAttemptRepository attempts;
	@Autowired UserRepository users;
	@Autowired SocietyRepository societies;
	@Autowired MembershipRepository memberships;
	@Autowired PlatformTransactionManager transactions;
	@Autowired SimulatedMembershipCredentialIssuer issuer;
	@Autowired MutableClock clock;
	@Autowired jakarta.persistence.EntityManager entityManager;
	UUID owner;
	UUID admin;
	UUID societyId;
	UUID memberId;
	UUID jobId;
	AuthenticatedWallet wallet;

	@BeforeEach
	void approvedMembership() {
		clock.now = NOW;
		issuer.setAvailable(true);
		new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
			User holder = users.save(new User("Holder", UUID.randomUUID() + "@test.invalid", UserStatus.ACTIVE));
			User reviewer = users.save(new User("Admin", UUID.randomUUID() + "@test.invalid", UserStatus.ACTIVE));
			Society society = societies.save(new Society("delivery-" + UUID.randomUUID(), "Delivery Club", "About", holder));
			society.approve(reviewer);
			Membership member = memberships.save(new Membership(holder, society, MembershipStatus.ACTIVE, NOW, NOW.plusSeconds(3600)));
			MembershipIssuanceJob job = jobs.save(MembershipIssuanceJob.forSocietyApproval(society, member, NOW));
			owner = holder.getId();
			admin = reviewer.getId();
			societyId = society.getId();
			memberId = member.getId();
			jobId = job.getId();
		});
		wallet = new AuthenticatedWallet(owner, "h".repeat(43), true);
	}

	@AfterEach
	void cleanup() {
		new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
			attempts.findAll().stream().filter(a -> a.getJobId().equals(jobId)).forEach(attempts::delete);
			attempts.flush();
			jobs.deleteById(jobId);
			jobs.flush();
			memberships.deleteById(memberId);
			memberships.flush();
			societies.deleteById(societyId);
			societies.flush();
			users.deleteById(owner);
			users.deleteById(admin);
		});
	}

	@Test
	void offerIsNotIssuedUntilReceiptAndListNeverLeaksCapabilities() {
		assertThat(service.list(owner, wallet)).singleElement().satisfies(s -> assertThat(s.canStart()).isTrue());
		var offer = service.start(owner, jobId, wallet);
		assertThat(offer.state()).isEqualTo("OFFERED");
		assertThat(offer.walletUri()).startsWith("unswsoc-simulated-issuance:");
		assertThat(service.list(owner, wallet).getFirst().walletUri()).isNull();
		assertThat(service.simulateReceipt(owner, jobId, wallet).state()).isEqualTo("ISSUED");
		assertThat(new MembershipInitialIssuanceService(attempts).find(memberships.findById(memberId).orElseThrow())).isEmpty();
		assertThat(service.start(owner, jobId, wallet).state()).isEqualTo("ISSUED");
		assertThat(attempts.findFirstByJobIdOrderByAttemptNumberDesc(jobId).orElseThrow().getAttemptNumber()).isEqualTo(1);
	}

	@Test
	void anotherOwnerCannotReadOrDispatchAndMissingBindingCannotStart() {
		assertThat(service.list(admin, wallet)).isEmpty();
		assertThatThrownBy(() -> service.start(admin, jobId, wallet))
				.isInstanceOfSatisfying(ResponseStatusException.class, e -> assertThat(e.getStatusCode()).isEqualTo(HttpStatus.NOT_FOUND));
		assertThatThrownBy(() -> service.status(owner, UUID.randomUUID(), wallet, false)).isInstanceOf(ResponseStatusException.class);
		assertThatThrownBy(() -> service.start(owner, jobId, null)).isInstanceOf(ResponseStatusException.class);
		assertThatThrownBy(() -> service.start(owner, jobId, new AuthenticatedWallet(owner, "h".repeat(43), false)))
				.isInstanceOf(ResponseStatusException.class);
		assertThat(attempts.findFirstByJobIdOrderByAttemptNumberDesc(jobId)).isEmpty();
	}

	@Test
	void simultaneousClicksCreateOnlyOneAttemptAndOneOffer() throws Exception {
		try (var pool = Executors.newFixedThreadPool(2)) {
			var first = pool.submit(() -> service.start(owner, jobId, wallet));
			var second = pool.submit(() -> service.start(owner, jobId, wallet));
			first.get(10, TimeUnit.SECONDS);
			second.get(10, TimeUnit.SECONDS);
		}
		assertThat(attempts.findFirstByJobIdOrderByAttemptNumberDesc(jobId).orElseThrow().getAttemptNumber()).isEqualTo(1);
		assertThat(service.status(owner, jobId, wallet, false).state()).isEqualTo("OFFERED");
	}

	@Test
	void uncertainStartSurvivesServiceReconstructionAndNeverResends() {
		issuer.setAvailable(false);
		assertThat(service.start(owner, jobId, wallet).state()).isEqualTo("UNCERTAIN");
		issuer.setAvailable(true);
		var restarted = new MembershipCredentialService(jobs, attempts,
				new MembershipIssuanceEligibilityService(jobs, clock), issuer, entityManager, transactions, clock, "");
		assertThat(restarted.start(owner, jobId, wallet).state()).isEqualTo("UNCERTAIN");
		assertThat(attempts.findFirstByJobIdOrderByAttemptNumberDesc(jobId).orElseThrow().getAttemptNumber()).isEqualTo(1);
	}

	@Test
	void confirmedExpiryAllowsANewAttemptButOutageDoesNotPretendExpiry() {
		service.start(owner, jobId, wallet);
		clock.now = NOW.plusSeconds(601);
		issuer.setAvailable(false);
		assertThatThrownBy(() -> service.status(owner, jobId, wallet, true)).isInstanceOf(ResponseStatusException.class);
		assertThat(service.status(owner, jobId, wallet, false).canStart()).isFalse();
		issuer.setAvailable(true);
		assertThat(service.status(owner, jobId, wallet, true).state()).isEqualTo("EXPIRED");
		var replacementWallet = new AuthenticatedWallet(owner, "x".repeat(43), true);
		assertThat(service.status(owner, jobId, replacementWallet, false).canStart()).isTrue();
		assertThat(service.start(owner, jobId, replacementWallet).state()).isEqualTo("OFFERED");
		assertThat(attempts.findFirstByJobIdOrderByAttemptNumberDesc(jobId).orElseThrow().getAttemptNumber()).isEqualTo(2);
	}

	@Test
	void suspensionAndDifferentWalletHideExistingHandoff() {
		service.start(owner, jobId, wallet);
		assertThat(service.status(owner, jobId, new AuthenticatedWallet(owner, "x".repeat(43), true), false).walletUri()).isNull();
		new TransactionTemplate(transactions).executeWithoutResult(ignored -> users.findById(owner).orElseThrow().setStatus(UserStatus.SUSPENDED));
		assertThat(service.status(owner, jobId, wallet, false).walletUri()).isNull();
		assertThat(service.status(owner, jobId, wallet, false).canStart()).isFalse();
	}

	@Test
	void strandedSendingMarkerBecomesUncertainWithoutAnotherPost() {
		service.start(owner, jobId, wallet);
		new TransactionTemplate(transactions).executeWithoutResult(ignored -> entityManager.createNativeQuery(
				"update membership_issuance_attempts set state = 'SENDING', issuance_id = null, wallet_uri = null where job_id = :job")
				.setParameter("job", jobId).executeUpdate());
		clock.now = NOW.plusSeconds(61);
		assertThat(service.status(owner, jobId, wallet, true).state()).isEqualTo("UNCERTAIN");
		assertThat(service.start(owner, jobId, wallet).state()).isEqualTo("UNCERTAIN");
		assertThat(attempts.findFirstByJobIdOrderByAttemptNumberDesc(jobId).orElseThrow().getAttemptNumber()).isEqualTo(1);
	}

	@Test
	void delayedPendingResponseCannotAuthorizeAnotherOfferUntilAPostDeadlineRead() {
		MembershipCredentialIssuer remote = mock(MembershipCredentialIssuer.class);
		when(remote.startIssuance(any())).thenAnswer(call -> {
			MembershipIssuanceRequest request = call.getArgument(0);
			return new MembershipCredentialOffer("a".repeat(22), URI.create("openid-credential-offer://?offer=test"),
					request.offerExpiresAt(), false);
		});
		when(remote.fetchIssuanceStatus(anyString())).thenAnswer(call -> {
			clock.now = NOW.plusSeconds(901);
			return new MembershipIssuanceResult(MembershipIssuanceStatus.PENDING, null, null, false);
		});
		var real = new MembershipCredentialService(jobs, attempts, new MembershipIssuanceEligibilityService(jobs, clock),
				remote, entityManager, transactions, clock, "membership_v1");
		var realWallet = new AuthenticatedWallet(owner, "h".repeat(43), false);
		real.start(owner, jobId, realWallet);
		clock.now = NOW.plusSeconds(899);
		assertThat(real.status(owner, jobId, realWallet, true).state()).isEqualTo("OFFERED");
		assertThat(real.status(owner, jobId, realWallet, true).state()).isEqualTo("EXPIRED");
	}

	@Test
	void onlyConfirmedRealIssuanceForTheExactCurrentTermCanSeedRenewal() {
		MembershipCredentialIssuer remote = mock(MembershipCredentialIssuer.class);
		when(remote.startIssuance(any())).thenAnswer(call -> {
			MembershipIssuanceRequest request = call.getArgument(0);
			assertThat(request.membershipId()).isEqualTo(memberId);
			return new MembershipCredentialOffer("a".repeat(22), URI.create("openid-credential-offer://?offer=test"),
					request.offerExpiresAt(), false);
		});
		when(remote.fetchIssuanceStatus(anyString())).thenReturn(new MembershipIssuanceResult(
				MembershipIssuanceStatus.ISSUED, URI.create("urn:uuid:" + UUID.randomUUID()), null, false));
		var real = new MembershipCredentialService(jobs, attempts, new MembershipIssuanceEligibilityService(jobs, clock),
				remote, entityManager, transactions, clock, "membership_v1");
		var realWallet = new AuthenticatedWallet(owner, "h".repeat(43), false);
		var trusted = new MembershipInitialIssuanceService(attempts);
		real.start(owner, jobId, realWallet);
		assertThat(trusted.find(memberships.findById(memberId).orElseThrow())).isEmpty();
		clock.now = NOW.plusSeconds(5);
		assertThat(real.status(owner, jobId, realWallet, true).state()).isEqualTo("ISSUED");
		assertThat(trusted.find(memberships.findById(memberId).orElseThrow())).hasValue(
				new ConfirmedMembershipIssuance("a".repeat(22), clock.now));
		assertThat(attempts.findConfirmedInitialIssuances(memberId, UUID.randomUUID(), NOW, NOW.plusSeconds(3600))).isEmpty();
		new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
			Membership membership = memberships.findById(memberId).orElseThrow();
			membership.renew(NOW.plusSeconds(10), NOW.plusSeconds(7200));
		});
		assertThat(trusted.find(memberships.findById(memberId).orElseThrow())).isEmpty();
	}

	@ParameterizedTest
	@ValueSource(strings = {"duplicate", "malformed", "simulated", "wrong_term"})
	@ExtendWith(OutputCaptureExtension.class)
	void untrustedOrAmbiguousReceiptsCannotSeedRealRenewal(String variant, CapturedOutput output) {
		new TransactionTemplate(transactions).executeWithoutResult(ignored -> {
			for (int number = 1; number <= ("duplicate".equals(variant) ? 2 : 1); number++) {
				boolean simulated = "simulated".equals(variant);
				Instant sourceJoinedAt = "wrong_term".equals(variant) ? NOW.minusSeconds(1) : NOW;
				var request = new MembershipIssuanceRequest(UUID.randomUUID(), memberId, societyId,
						"membership_v1", "h".repeat(43), sourceJoinedAt, NOW.plusSeconds(3600), NOW.plusSeconds(600));
				var attempt = new MembershipIssuanceAttempt(jobId, number, request, simulated, NOW,
						sourceJoinedAt, NOW.plusSeconds(3600));
				String issuanceId = "malformed".equals(variant) ? "not/a-valid-issuance" : "a".repeat(22);
				attempt.offered(new MembershipCredentialOffer(issuanceId,
						URI.create("openid-credential-offer://?offer=test"), request.offerExpiresAt(), simulated));
				attempt.apply(new MembershipIssuanceResult(MembershipIssuanceStatus.ISSUED,
						URI.create("urn:uuid:" + UUID.randomUUID()), null, simulated), NOW);
				attempts.saveAndFlush(attempt);
			}
		});
		assertThat(new MembershipInitialIssuanceService(attempts).find(memberships.findById(memberId).orElseThrow())).isEmpty();
		var warnings = output.getOut().lines().filter(line -> line.contains("event=membership_initial_issuance_ambiguous")).toList();
		if ("duplicate".equals(variant)) {
			assertThat(warnings).singleElement().satisfies(line -> assertThat(line).doesNotContain(
					owner.toString(), memberId.toString(), jobId.toString(), "a".repeat(22), "h".repeat(43)));
		} else {
			assertThat(warnings).isEmpty();
		}
	}

}
