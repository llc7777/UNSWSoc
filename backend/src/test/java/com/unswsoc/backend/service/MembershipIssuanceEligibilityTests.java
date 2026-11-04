package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.entity.MembershipIssuanceJobStatus;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MembershipIssuanceEligibilityService.class)
class MembershipIssuanceEligibilityTests {

	private static final Instant NOW = Instant.parse("2026-10-27T08:00:00.123456Z");
	private static final Instant START = NOW.minusSeconds(3600);
	private static final Instant END = NOW.plusSeconds(3600);

	@TestConfiguration
	static class TestClock {
		@Bean
		Clock clock() {
			return mock(Clock.class);
		}
	}

	@Autowired
	private MembershipIssuanceEligibilityService eligibility;
	@Autowired
	private MembershipIssuanceJobRepository jobs;
	@Autowired
	private MembershipRepository memberships;
	@Autowired
	private MembershipApplicationRepository applications;
	@Autowired
	private UserRepository users;
	@Autowired
	private SocietyRepository societies;
	@Autowired
	private EntityManager entityManager;
	@Autowired
	private JdbcTemplate jdbc;
	@Autowired
	private Clock clock;

	private User holder;
	private User executive;
	private Society society;
	private Membership membership;
	private MembershipApplication application;
	private MembershipIssuanceJob job;

	@BeforeEach
	void queuedApprovedMembership() {
		when(clock.instant()).thenReturn(NOW);
		holder = user("Holder");
		executive = user("Executive");
		society = societies.save(new Society("eligibility-" + UUID.randomUUID(), "Eligibility Club", "About", SocietyStatus.APPROVED));
		membership = memberships.save(new Membership(holder, society, MembershipStatus.ACTIVE, START, END));
		application = applications.save(new MembershipApplication(holder, society, ApplicationStatus.APPROVED,
				START.minusSeconds(60), START, executive));
		job = jobs.save(new MembershipIssuanceJob(application, membership, START));
		entityManager.flush();
	}

	@Test
	void matchingCurrentTermIsEligibleWithoutAnIssuerOrWalletBean() {
		entityManager.clear();
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.ELIGIBLE);
		assertThat(eligibility.check(job.getId()).isEligible()).isTrue();
		assertThat(jobs.findById(job.getId()).orElseThrow().getStatus())
				.isEqualTo(MembershipIssuanceJobStatus.WAITING_FOR_HOLDER);
		assertThat(jobs.findAllByMembershipIdOrderByQueuedAtAsc(membership.getId())).hasSize(1);
	}

	@Test
	void termStartsInclusivelyAndExpiresExclusivelyAtFullStoredPrecision() {
		when(clock.instant()).thenReturn(START.minusNanos(1));
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_NOT_STARTED);
		when(clock.instant()).thenReturn(START);
		assertThat(eligibility.check(job.getId()).isEligible()).isTrue();
		when(clock.instant()).thenReturn(END.minusNanos(1));
		assertThat(eligibility.check(job.getId()).isEligible()).isTrue();
		when(clock.instant()).thenReturn(END);
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_EXPIRED);
		when(clock.instant()).thenReturn(END.plusSeconds(1));
		assertThat(eligibility.check(job.getId()).isEligible()).isFalse();
	}

	@ParameterizedTest
	@EnumSource(value = MembershipStatus.class, names = {"REVOKED", "EXPIRED"})
	void inactiveMembershipIsRefusedEvenWhenItsDatesAreStillCurrent(MembershipStatus status) {
		jdbc.update("update memberships set status = ? where id = ?", status.name(), membership.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_NOT_ACTIVE);
	}

	@Test
	void aMembershipRevokedByAnExecutiveCanNoLongerHaveItsCredentialIssued() {
		assertThat(eligibility.check(job.getId()).isEligible()).isTrue();

		membership.revoke(executive, "Removed by the committee", NOW);
		entityManager.flush();
		entityManager.clear();

		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_NOT_ACTIVE);
		assertThat(jobs.findById(job.getId()).orElseThrow().getStatus())
				.isEqualTo(MembershipIssuanceJobStatus.WAITING_FOR_HOLDER);
	}

	@Test
	void aPreviouslyEligibleCheckDoesNotAuthorizeALaterCheckAfterRevocation() {
		assertThat(eligibility.check(job.getId()).isEligible()).isTrue();
		// Keep the managed object cached as ACTIVE. The scalar query must still see the SQL update.
		jdbc.update("update memberships set status = 'REVOKED' where id = ?", membership.getId());
		assertThat(membership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_NOT_ACTIVE);
		assertThat(job.getStatus()).isEqualTo(MembershipIssuanceJobStatus.WAITING_FOR_HOLDER);
	}

	@Test
	void changedStartRejectsTheOldJobEvenWhenExpiryMatches() {
		jdbc.update("update memberships set joined_at = ? where id = ?", Timestamp.from(START.plusSeconds(1)), membership.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_TERM_CHANGED);
	}

	@Test
	void changedExpiryRejectsTheOldJobEvenWhenStartMatches() {
		jdbc.update("update memberships set expires_at = ? where id = ?", Timestamp.from(END.plusSeconds(1)), membership.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_TERM_CHANGED);
	}

	@Test
	void removingMembershipExpiryCannotTurnAnOldJobIntoAnUnlimitedCredential() {
		jdbc.update("update memberships set expires_at = null where id = ?", membership.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_TERM_CHANGED);
	}

	@Test
	void renewalLeavesOldJobIneligibleAndOnlyTheNewTermsJobEligible() {
		membership.renew(NOW, END.plusSeconds(3600));
		MembershipApplication renewal = applications.save(new MembershipApplication(holder, society, ApplicationStatus.APPROVED,
				NOW.minusSeconds(60), NOW, executive));
		MembershipIssuanceJob newJob = jobs.save(new MembershipIssuanceJob(renewal, membership, NOW));
		entityManager.flush();
		entityManager.clear();

		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_TERM_CHANGED);
		assertThat(eligibility.check(newJob.getId())).isEqualTo(MembershipIssuanceEligibility.ELIGIBLE);
		assertThat(jobs.findById(job.getId()).orElseThrow().getValidUntil()).isEqualTo(END);
	}

	@Test
	void applicationMustStillBeApproved() {
		application.reject(executive, NOW);
		entityManager.flush();
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.APPLICATION_NOT_APPROVED);
	}

	@Test
	void membershipCannotBeReassignedToAnotherStudent() {
		User other = user("Other student");
		entityManager.flush();
		jdbc.update("update memberships set user_id = ? where id = ?", other.getId(), membership.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_MISMATCH);
	}

	@Test
	void membershipCannotBeReassignedToAnotherSociety() {
		Society other = societies.save(new Society("other-" + UUID.randomUUID(), "Other Club", "About", SocietyStatus.APPROVED));
		entityManager.flush();
		jdbc.update("update memberships set society_id = ? where id = ?", other.getId(), membership.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_MISMATCH);
	}

	@Test
	void suspendedHolderIsRefusedWithoutRelyingOnAnHttpSession() {
		holder.setStatus(UserStatus.SUSPENDED);
		entityManager.flush();
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.ACCOUNT_NOT_ACTIVE);
	}

	@ParameterizedTest
	@EnumSource(value = SocietyStatus.class, names = {"PENDING", "REJECTED", "SUSPENDED"})
	void societyMustStillBeApproved(SocietyStatus status) {
		jdbc.update("update societies set status = ? where id = ?", status.name(), society.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.SOCIETY_NOT_APPROVED);
	}

	@Test
	void missingJobIsNotEligible() {
		assertThat(eligibility.check(UUID.randomUUID())).isEqualTo(MembershipIssuanceEligibility.JOB_NOT_FOUND);
	}

	private User user(String name) {
		return users.save(new User(name, UUID.randomUUID() + "@eligibility.test", UserStatus.ACTIVE));
	}
}
