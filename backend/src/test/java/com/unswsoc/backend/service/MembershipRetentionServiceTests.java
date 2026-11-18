package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * Ended memberships older than the retention period are removed and counted (H18CBANANA-71). Committed rows,
 * because the job runs its own transactions. The job covers every society, so a test asserts on its own
 * society and never on the job's total.
 */
@SpringBootTest(properties = {"app.seed.enabled=false", "unswsoc.membership-expiry.enabled=false"})
class MembershipRetentionServiceTests {

	private static final Instant NOW = Instant.parse("2026-11-18T00:00:00Z");
	private static final Clock CLOCK = Clock.fixed(NOW, ZoneOffset.UTC);

	@Autowired private JdbcTemplate jdbc;
	@Autowired private PlatformTransactionManager transactions;
	@Autowired private UserRepository users;
	@Autowired private SocietyRepository societies;
	@Autowired private MembershipRepository memberships;

	private final List<UUID> userIds = new ArrayList<>();
	private final List<UUID> societyIds = new ArrayList<>();
	private Society society;
	private User reviewer;

	@BeforeEach
	void aSociety() {
		society = society();
		reviewer = user();
	}

	@AfterEach
	void removeFixtures() {
		for (UUID id : societyIds) {
			jdbc.update("DELETE FROM ended_membership_counts WHERE society_id = ?", id);
			jdbc.update("DELETE FROM membership_issuance_attempts WHERE job_id IN "
					+ "(SELECT id FROM membership_issuance_jobs WHERE membership_id IN "
					+ "(SELECT id FROM memberships WHERE society_id = ?))", id);
			jdbc.update("DELETE FROM membership_issuance_jobs WHERE membership_id IN "
					+ "(SELECT id FROM memberships WHERE society_id = ?)", id);
			jdbc.update("DELETE FROM membership_renewals WHERE membership_id IN "
					+ "(SELECT id FROM memberships WHERE society_id = ?)", id);
			jdbc.update("DELETE FROM memberships WHERE society_id = ?", id);
			jdbc.update("DELETE FROM membership_applications WHERE society_id = ?", id);
			jdbc.update("DELETE FROM societies WHERE id = ?", id);
		}
		for (UUID id : userIds) {
			jdbc.update("DELETE FROM users WHERE id = ?", id);
		}
	}

	@Test
	void endedMembershipsOlderThanTheRetentionPeriodAreRemovedAndCounted() {
		Membership expiredLongAgo = expired(society, "2025-06-01T00:00:00Z");
		Membership expiredLastYear = expired(society, "2024-12-31T23:00:00Z");
		Membership revokedLongAgo = revoked(society, "2025-02-01T00:00:00Z");

		assertThat(service(12, 200).removeOldEndedMemberships()).isGreaterThanOrEqualTo(3);

		assertThat(exists(expiredLongAgo)).isFalse();
		assertThat(exists(expiredLastYear)).isFalse();
		assertThat(exists(revokedLongAgo)).isFalse();
		assertThat(count(society, 2025)).isEqualTo(2);
		assertThat(count(society, 2024)).isEqualTo(1);
	}

	@Test
	void recentlyEndedActiveAndUnknownEndMembershipsAreKept() {
		Membership expiredRecently = expired(society, "2025-12-01T00:00:00Z");
		Membership justInsideTheCutoff = expired(society, "2025-11-18T00:00:01Z");
		Membership revokedRecently = revoked(society, "2026-05-01T00:00:00Z");
		Membership revokedWithNoTime = revoked(society, null);
		Membership active = member(society, MembershipStatus.ACTIVE, Instant.parse("2025-01-01T00:00:00Z"));

		service(12, 200).removeOldEndedMemberships();

		for (Membership kept : List.of(expiredRecently, justInsideTheCutoff, revokedRecently, revokedWithNoTime, active)) {
			assertThat(exists(kept)).isTrue();
		}
		assertThat(totalCounts(society)).isZero();
	}

	@Test
	void theRetentionPeriodIsTheConfiguredNumberOfMonths() {
		Membership endedFourteenMonthsAgo = expired(society, "2025-09-18T00:00:00Z");
		Membership endedSevenMonthsAgo = expired(society, "2026-04-18T00:00:00Z");

		assertThat(service(12, 200).removeOldEndedMemberships()).isGreaterThanOrEqualTo(1);
		assertThat(exists(endedFourteenMonthsAgo)).isFalse();
		assertThat(exists(endedSevenMonthsAgo)).isTrue();

		assertThat(service(6, 200).removeOldEndedMemberships()).isGreaterThanOrEqualTo(1);
		assertThat(exists(endedSevenMonthsAgo)).isFalse();
	}

	@Test
	void aSuspendedSocietyKeepsEverything() {
		Society frozen = society();
		jdbc.update("UPDATE societies SET status = 'SUSPENDED', suspension_reason = 'Under review', "
				+ "suspended_at = now() WHERE id = ?", frozen.getId());
		Membership old = expired(frozen, "2024-01-01T00:00:00Z");

		service(12, 200).removeOldEndedMemberships();

		assertThat(exists(old)).isTrue();
		assertThat(totalCounts(frozen)).isZero();

		jdbc.update("UPDATE societies SET status = 'APPROVED', suspension_reason = NULL, suspended_at = NULL "
				+ "WHERE id = ?", frozen.getId());
		assertThat(service(12, 200).removeOldEndedMemberships()).isGreaterThanOrEqualTo(1);
		assertThat(exists(old)).isFalse();
	}

	@Test
	void issuanceAndRenewalRecordsGoWithTheMembershipButTheApplicationStays() {
		Membership old = expired(society, "2025-06-01T00:00:00Z");
		UUID application = application(old.getUser());
		UUID job = issuanceJob(old, application);
		issuanceAttempt(job);
		renewal(old);

		assertThat(service(12, 200).removeOldEndedMemberships()).isGreaterThanOrEqualTo(1);

		assertThat(exists(old)).isFalse();
		assertThat(rows("membership_issuance_jobs", "id", job)).isZero();
		assertThat(rows("membership_issuance_attempts", "job_id", job)).isZero();
		assertThat(rows("membership_renewals", "membership_id", old.getId())).isZero();
		assertThat(rows("membership_applications", "id", application)).isEqualTo(1);
	}

	@Test
	void everyBatchIsRemovedAndASecondRunChangesNothing() {
		for (int i = 0; i < 5; i++) {
			expired(society, "2025-06-0" + (i + 1) + "T00:00:00Z");
		}

		assertThat(service(12, 2).removeOldEndedMemberships()).isGreaterThanOrEqualTo(5);
		assertThat(count(society, 2025)).isEqualTo(5);

		service(12, 2).removeOldEndedMemberships();
		assertThat(count(society, 2025)).isEqualTo(5);
	}

	@Test
	void aFailureInABatchLeavesTheMembershipsAndTheCountsUnchanged() {
		Membership old = expired(society, "2025-06-01T00:00:00Z");
		jdbc.execute("CREATE TABLE retention_test_blocker (membership_id UUID NOT NULL REFERENCES memberships(id))");
		try {
			jdbc.update("INSERT INTO retention_test_blocker (membership_id) VALUES (?)", old.getId());

			assertThatThrownBy(() -> service(12, 200).removeOldEndedMemberships()).isInstanceOf(RuntimeException.class);

			assertThat(exists(old)).isTrue();
			assertThat(totalCounts(society)).isZero();
		} finally {
			jdbc.execute("DROP TABLE retention_test_blocker");
		}
	}

	@Test
	void aReturningStudentCanJoinAgainOnceTheOldMembershipIsGone() {
		Membership old = expired(society, "2025-06-01T00:00:00Z");
		User student = old.getUser();

		service(12, 200).removeOldEndedMemberships();
		Membership again = memberships.save(new Membership(student, society, MembershipStatus.ACTIVE,
				NOW.minus(1, ChronoUnit.DAYS), NOW.plus(365, ChronoUnit.DAYS)));

		assertThat(exists(again)).isTrue();
		assertThat(again.getId()).isNotEqualTo(old.getId());
	}

	@Test
	void theRetentionPeriodAndBatchSizeMustBePositive() {
		assertThatThrownBy(() -> service(0, 200)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> service(12, 0)).isInstanceOf(IllegalArgumentException.class);
	}

	private MembershipRetentionService service(int months, int batchSize) {
		return new MembershipRetentionService(jdbc, transactions, CLOCK, months, batchSize);
	}

	private Membership expired(Society club, String expiresAt) {
		return member(club, MembershipStatus.EXPIRED, Instant.parse(expiresAt));
	}

	private Membership member(Society club, MembershipStatus status, Instant expiresAt) {
		return memberships.save(new Membership(user(), club, status, expiresAt.minus(365, ChronoUnit.DAYS), expiresAt));
	}

	private Membership revoked(Society club, String revokedAt) {
		Membership revoked = member(club, MembershipStatus.ACTIVE, Instant.parse("2027-01-01T00:00:00Z"));
		if (revokedAt == null) {
			jdbc.update("UPDATE memberships SET status = 'REVOKED' WHERE id = ?", revoked.getId());
		} else {
			jdbc.update("UPDATE memberships SET status = 'REVOKED', revoked_at = ?, revoked_by_id = ?, "
					+ "revocation_reason = 'Test' WHERE id = ?", Timestamp.from(Instant.parse(revokedAt)),
					reviewer.getId(), revoked.getId());
		}
		return revoked;
	}

	private UUID application(User applicant) {
		UUID id = UUID.randomUUID();
		jdbc.update("INSERT INTO membership_applications (id, applicant_id, society_id, status, applied_at, "
				+ "reviewed_at, reviewed_by_id) VALUES (?, ?, ?, 'APPROVED', ?, ?, ?)", id, applicant.getId(),
				society.getId(), Timestamp.from(NOW.minus(500, ChronoUnit.DAYS)),
				Timestamp.from(NOW.minus(499, ChronoUnit.DAYS)), reviewer.getId());
		return id;
	}

	private UUID issuanceJob(Membership membership, UUID application) {
		UUID id = UUID.randomUUID();
		Instant from = NOW.minus(499, ChronoUnit.DAYS);
		jdbc.update("INSERT INTO membership_issuance_jobs (id, application_id, membership_id, status, queued_at, "
				+ "valid_from, valid_until) VALUES (?, ?, ?, 'WAITING_FOR_HOLDER', ?, ?, ?)", id, application,
				membership.getId(), Timestamp.from(from.plusSeconds(1)), Timestamp.from(from),
				Timestamp.from(from.plus(365, ChronoUnit.DAYS)));
		return id;
	}

	private void issuanceAttempt(UUID job) {
		Instant from = NOW.minus(499, ChronoUnit.DAYS);
		jdbc.update("INSERT INTO membership_issuance_attempts (id, job_id, attempt_number, credential_reference, "
				+ "source_joined_at, source_expires_at, valid_from, valid_until, state, simulated, started_at, "
				+ "offer_expires_at, configuration_id, recipient_thumbprint) "
				+ "VALUES (?, ?, 1, ?, ?, ?, ?, ?, 'FAILED', true, ?, ?, 'test', ?)", UUID.randomUUID(), job,
				UUID.randomUUID(), Timestamp.from(from), Timestamp.from(from.plus(365, ChronoUnit.DAYS)),
				Timestamp.from(from), Timestamp.from(from.plus(365, ChronoUnit.DAYS)), Timestamp.from(from),
				Timestamp.from(from.plusSeconds(600)), "a".repeat(43));
	}

	private void renewal(Membership membership) {
		jdbc.update("INSERT INTO membership_renewals (id, membership_id, source_expires_at, "
				+ "source_credential_reference, source_generation, replacement_reference, status, requested_at, "
				+ "approval_required, simulated) VALUES (?, ?, ?, ?, 1, ?, 'REJECTED', ?, false, true)",
				UUID.randomUUID(), membership.getId(), Timestamp.from(membership.getExpiresAt()), UUID.randomUUID(),
				UUID.randomUUID(), Timestamp.from(NOW.minus(500, ChronoUnit.DAYS)));
	}

	private boolean exists(Membership membership) {
		return rows("memberships", "id", membership.getId()) == 1;
	}

	private long rows(String table, String column, UUID id) {
		return jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE " + column + " = ?", Long.class, id);
	}

	private long count(Society club, int year) {
		List<Long> found = jdbc.queryForList("SELECT ended_count FROM ended_membership_counts "
				+ "WHERE society_id = ? AND ended_year = ?", Long.class, club.getId(), year);
		return found.isEmpty() ? 0 : found.get(0);
	}

	private long totalCounts(Society club) {
		return jdbc.queryForObject("SELECT coalesce(sum(ended_count), 0) FROM ended_membership_counts "
				+ "WHERE society_id = ?", Long.class, club.getId());
	}

	private User user() {
		User saved = users.save(new User("Retention " + UUID.randomUUID(), UUID.randomUUID() + "@retention.test",
				UserStatus.ACTIVE));
		userIds.add(saved.getId());
		return saved;
	}

	private Society society() {
		Society saved = societies.save(new Society("retention-" + UUID.randomUUID(), "Retention Club", "About",
				SocietyStatus.APPROVED));
		societyIds.add(saved.getId());
		return saved;
	}
}
