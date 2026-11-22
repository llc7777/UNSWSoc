package com.unswsoc.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.unswsoc.backend.config.ActivityDataSeeder;
import com.unswsoc.backend.config.DataSeeder;
import com.unswsoc.backend.entity.AttendanceRecord;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteParticipation;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import com.unswsoc.backend.service.MembershipHistory;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class ActivityDataSeedingTests {

	private static final String ALICE_EMAIL = "alice.student@example.test";
	private static final String BOB_EMAIL = "bob.student@example.test";
	private static final String EMMA_EMAIL = "emma.executive@example.test";
	private static final String CHESS_EVENT = "chess-social";
	private static final String CHECK_IN_DEMO = "chess-check-in-demo";
	private static final String CODING_EVENT = "coding-workshop";
	private static final String CHESS_VOTE = "chess-activity";
	private static final String CODING_VOTE = "coding-workshop-topic";
	private static final Instant FIXTURE_TIME = Instant.parse("2026-01-06T09:00:00Z");

	@Autowired
	private UserRepository users;
	@Autowired
	private SocietyRepository societies;
	@Autowired
	private MembershipRepository memberships;
	@Autowired
	private MembershipHistory membershipHistory;
	@Autowired
	private RoleRepository roles;
	@Autowired
	private RoleAssignmentRepository assignments;
	@Autowired
	private MembershipApplicationRepository applications;
	@Autowired
	private CredentialVerificationResultRepository verifications;
	@Autowired
	private ActivityDataSeeder activityDataSeeder;
	@Autowired
	private EventRepository events;
	@Autowired
	private EventRegistrationRepository registrations;
	@Autowired
	private AttendanceRecordRepository attendance;
	@Autowired
	private VoteRepository votes;
	@Autowired
	private VoteOptionRepository options;
	@Autowired
	private VoteBallotRepository ballots;
	@Autowired
	private VoteParticipationRepository participations;
	@Autowired
	private EntityManager entityManager;
	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void seedsAllActivityTablesWithExpectedCounts() {
		seed();

		assertEquals(3, events.count());
		assertEquals(3, registrations.count());
		assertEquals(2, attendance.count());
		assertEquals(2, votes.count());
		assertEquals(4, options.count());
		assertEquals(3, ballots.count());
		assertEquals(3, participations.count());
		assertEquals(7, verifications.count());
		assertEquals(2, verificationCount(VerificationPurpose.STUDENT_ELIGIBILITY));
		assertEquals(2, verificationCount(VerificationPurpose.EVENT_CHECK_IN));
		assertEquals(3, verificationCount(VerificationPurpose.VOTING_ELIGIBILITY));
	}

	@Test
	void checkInDemoStartsWithoutAttendanceAndPreservesRealDoorDecisionsOnRepeatSeed() {
		seed();
		Event demo = event(CHECK_IN_DEMO);
		assertEquals("chess", demo.getSociety().getSlug());
		assertEquals(EventStatus.PUBLISHED, demo.getStatus());
		assertFalse(demo.getStartsAt().isAfter(FIXTURE_TIME));
		assertTrue(demo.getEndsAt().isAfter(FIXTURE_TIME));
		assertTrue(attendance.findAllByEventId(demo.getId()).isEmpty());
		CredentialVerificationResult outcome = verifications.save(
				verification(user(ALICE_EMAIL), VerificationPurpose.EVENT_CHECK_IN, VerificationStatus.VALID));
		AttendanceRecord checkedIn = attendance.saveAndFlush(new AttendanceRecord(demo, user(ALICE_EMAIL),
				outcome, FIXTURE_TIME));
		UUID attendanceId = checkedIn.getId();
		jdbc.update("UPDATE events SET status = 'CANCELLED' WHERE id = ?", demo.getId());
		entityManager.clear();

		seed();

		assertEquals(EventStatus.CANCELLED, event(CHECK_IN_DEMO).getStatus());
		assertEquals(List.of(attendanceId), attendance.findAllByEventId(demo.getId()).stream()
				.map(AttendanceRecord::getId).toList());
	}

	@Test
	void keepsActivityRelationsWithinTheirSocietiesAndMockPersonas() {
		seed();

		assertEquals("chess", event(CHESS_EVENT).getSociety().getSlug());
		assertEquals("coding", event(CODING_EVENT).getSociety().getSlug());
		assertEquals(EventStatus.COMPLETED, event(CHESS_EVENT).getStatus());
		assertEquals(EventStatus.PUBLISHED, event(CODING_EVENT).getStatus());
		assertEquals(VoteStatus.CLOSED, vote(CHESS_VOTE).getStatus());
		assertEquals(VoteStatus.OPEN, vote(CODING_VOTE).getStatus());
		assertEquals("chess", vote(CHESS_VOTE).getSociety().getSlug());
		assertEquals("coding", vote(CODING_VOTE).getSociety().getSlug());
		assertRegistration(ALICE_EMAIL, CHESS_EVENT);
		assertRegistration(EMMA_EMAIL, CHESS_EVENT);
		assertRegistration(BOB_EMAIL, CODING_EVENT);
		assertTrue(registrations.findByEventIdAndUserId(event(CODING_EVENT).getId(), user(EMMA_EMAIL).getId())
				.isEmpty());
		assertTrue(attendance.findByEventIdAndUserId(event(CODING_EVENT).getId(), user(BOB_EMAIL).getId())
				.isEmpty());
		assertTrue(participations.findByVoteIdAndUserId(vote(CODING_VOTE).getId(), user(EMMA_EMAIL).getId()).isEmpty());
		assertTrue(assignments.existsByUserIdAndRoleNameAndSocietyId(user(EMMA_EMAIL).getId(), RoleName.EXECUTIVE,
				event(CHESS_EVENT).getSociety().getId()));
		assertFalse(assignments.existsByUserIdAndRoleNameAndSocietyId(user(EMMA_EMAIL).getId(), RoleName.EXECUTIVE,
				event(CODING_EVENT).getSociety().getId()));
		assertEquals(Set.of(user(ALICE_EMAIL).getId(), user(EMMA_EMAIL).getId()),
				Set.copyOf(participations.findAllByVoteId(vote(CHESS_VOTE).getId()).stream()
						.map(participation -> participation.getUser().getId()).toList()));
		assertEquals(List.of(user(BOB_EMAIL).getId()), participations.findAllByVoteId(vote(CODING_VOTE).getId()).stream()
				.map(participation -> participation.getUser().getId()).toList());
		assertEquals(List.of("Beginner workshop", "Friendly tournament"), ballotLabels(CHESS_VOTE));
		assertEquals(List.of("Web development"), ballotLabels(CODING_VOTE));
		for (VoteBallot ballot : ballots.findAll()) {
			assertEquals(ballot.getVote().getId(), ballot.getOption().getVote().getId());
		}
	}

	@Test
	void storesCheckInAndVotingOutcomesSeparatelyWithoutApplicationLinks() {
		seed();

		Set<UUID> resultIds = new HashSet<>();
		for (AttendanceRecord record : attendance.findAll()) {
			assertEquals(event(CHESS_EVENT).getId(), record.getEvent().getId());
			assertTrue(List.of(user(ALICE_EMAIL).getId(), user(EMMA_EMAIL).getId()).contains(record.getUser().getId()));
			assertOutcome(record.getVerificationResult(), record.getUser(), VerificationPurpose.EVENT_CHECK_IN);
			resultIds.add(record.getVerificationResult().getId());
		}
		for (VoteParticipation participation : participations.findAll()) {
			assertOutcome(participation.getVerificationResult(), participation.getUser(),
					VerificationPurpose.VOTING_ELIGIBILITY);
			resultIds.add(participation.getVerificationResult().getId());
		}
		assertEquals(5, resultIds.size());
	}

	@Test
	void repeatedSeedPreservesActivityAndVerificationIdentities() {
		seed();
		Map<String, List<String>> firstRun = persistedIdentities();

		seed();

		assertEquals(firstRun, persistedIdentities());
	}

	@Test
	void preservesExistingActivityDecisionsAndLabels() {
		seed();
		Map<String, List<String>> firstRun = persistedIdentities();
		UUID codingEventId = event(CODING_EVENT).getId();
		UUID codingVoteId = vote(CODING_VOTE).getId();
		UUID bobRegistrationId = registration(CODING_EVENT, BOB_EMAIL).getId();
		UUID optionId = option(CODING_VOTE, 1).getId();
		jdbc.update("UPDATE events SET title = ?, status = 'CANCELLED' WHERE id = ?", "Preserved event", codingEventId);
		jdbc.update("UPDATE votes SET title = ?, status = 'CLOSED' WHERE id = ?", "Preserved vote", codingVoteId);
		jdbc.update("UPDATE event_registrations SET status = 'CANCELLED' WHERE id = ?", bobRegistrationId);
		jdbc.update("UPDATE vote_options SET label = ? WHERE id = ?", "Preserved option", optionId);
		entityManager.clear();

		seed();

		assertEquals(firstRun, persistedIdentities());
		assertEquals("Preserved event", event(CODING_EVENT).getTitle());
		assertEquals(EventStatus.CANCELLED, event(CODING_EVENT).getStatus());
		assertEquals("Preserved vote", vote(CODING_VOTE).getTitle());
		assertEquals(VoteStatus.CLOSED, vote(CODING_VOTE).getStatus());
		assertEquals(EventRegistrationStatus.CANCELLED, registration(CODING_EVENT, BOB_EMAIL).getStatus());
		assertEquals("Preserved option", option(CODING_VOTE, 1).getLabel());
	}

	@Test
	void doesNotCreateActivityParticipationForExistingSuspendedUser() {
		User alice = users.save(new User("Alice", ALICE_EMAIL, UserStatus.SUSPENDED));
		UUID aliceId = alice.getId();

		seed();

		assertEquals(UserStatus.SUSPENDED, user(ALICE_EMAIL).getStatus());
		assertTrue(registrations.findByEventIdAndUserId(event(CHESS_EVENT).getId(), aliceId).isEmpty());
		assertTrue(attendance.findByEventIdAndUserId(event(CHESS_EVENT).getId(), aliceId).isEmpty());
		assertTrue(participations.findByVoteIdAndUserId(vote(CHESS_VOTE).getId(), aliceId).isEmpty());
		assertEquals(2, ballots.count());
		assertEquals(2, participations.count());
		assertTrue(verifications.findAllByUserId(aliceId).stream().allMatch(
				result -> result.getVerificationPurpose() == VerificationPurpose.STUDENT_ELIGIBILITY));
	}

	@Test
	void cancelledRegistrationDoesNotRegainAttendanceOrVerification() {
		seed();
		UUID aliceId = user(ALICE_EMAIL).getId();
		UUID eventId = event(CHESS_EVENT).getId();
		AttendanceRecord existingAttendance = attendance.findByEventIdAndUserId(eventId, aliceId).orElseThrow();
		UUID resultId = existingAttendance.getVerificationResult().getId();
		// Only transactional test fixtures are removed to represent a cancelled, unchecked registration.
		jdbc.update("DELETE FROM attendance_records WHERE id = ?", existingAttendance.getId());
		jdbc.update("DELETE FROM credential_verification_results WHERE id = ?", resultId);
		jdbc.update("UPDATE event_registrations SET status = 'CANCELLED' WHERE event_id = ? AND user_id = ?",
				eventId, aliceId);
		entityManager.clear();
		Map<String, List<String>> beforeRepeat = persistedIdentities();

		seed();

		assertEquals(beforeRepeat, persistedIdentities());
		assertEquals(EventRegistrationStatus.CANCELLED, registration(CHESS_EVENT, ALICE_EMAIL).getStatus());
		assertTrue(attendance.findByEventIdAndUserId(eventId, aliceId).isEmpty());
		assertTrue(verifications.findAllByUserId(aliceId).stream().noneMatch(
				result -> result.getVerificationPurpose() == VerificationPurpose.EVENT_CHECK_IN));
	}

	@Test
	void rejectsDuplicateRegistrationForEventAndUser() {
		seed();

		EventRegistration duplicate = new EventRegistration(user(ALICE_EMAIL), event(CHESS_EVENT),
				EventRegistrationStatus.REGISTERED, Instant.parse("2026-01-09T09:00:00Z"));
		assertThrows(DataIntegrityViolationException.class, () -> registrations.saveAndFlush(duplicate));
	}

	@Test
	void rejectsDuplicateAttendanceForEventAndUser() {
		seed();

		AttendanceRecord duplicate = new AttendanceRecord(event(CHESS_EVENT), user(ALICE_EMAIL), null,
				Instant.parse("2026-01-10T09:15:00Z"));
		assertThrows(DataIntegrityViolationException.class, () -> attendance.saveAndFlush(duplicate));
	}

	@Test
	void rejectsDuplicateParticipationForVoteAndUser() {
		seed();

		VoteParticipation duplicate = new VoteParticipation(vote(CHESS_VOTE), user(ALICE_EMAIL), null);
		assertThrows(DataIntegrityViolationException.class, () -> participations.saveAndFlush(duplicate));
	}

	@Test
	void rejectsDuplicateOptionPositionWithinVote() {
		seed();

		VoteOption duplicate = new VoteOption(vote(CHESS_VOTE), "Duplicate position", 1);
		assertThrows(DataIntegrityViolationException.class, () -> options.saveAndFlush(duplicate));
	}

	@Test
	void databaseRejectsBallotWhoseOptionBelongsToAnotherVote() {
		seed();

		// Direct SQL bypasses constructor checks and exercises the composite foreign key.
		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"INSERT INTO vote_ballots (id, vote_id, option_id) VALUES (?, ?, ?)",
				UUID.randomUUID(), vote(CODING_VOTE).getId(), option(CHESS_VOTE, 1).getId()));
	}

	@Test
	void constructorsRejectInvalidActivityDatesAndOptionPosition() {
		seed();

		assertThrows(IllegalArgumentException.class, () -> new Event("invalid-event", event(CHESS_EVENT).getSociety(),
				"Invalid event", "Mock", "Mock location", FIXTURE_TIME, FIXTURE_TIME, 50, EventEligibility.MEMBERS_ONLY,
				EventStatus.DRAFT));
		assertThrows(IllegalArgumentException.class, () -> new Vote("invalid-vote", vote(CHESS_VOTE).getSociety(),
				"Invalid vote", "Mock", FIXTURE_TIME, FIXTURE_TIME, FIXTURE_TIME, VoteStatus.DRAFT));
		assertThrows(IllegalArgumentException.class, () -> new VoteOption(vote(CHESS_VOTE), "Invalid position", 0));
	}

	@Test
	void databaseRejectsEventEndAtOrBeforeStart() {
		seed();

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"UPDATE events SET ends_at = starts_at WHERE id = ?", event(CHESS_EVENT).getId()));
	}

	@Test
	void databaseRejectsVoteCloseAtOrBeforeOpen() {
		seed();

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"UPDATE votes SET closes_at = opens_at WHERE id = ?", vote(CHESS_VOTE).getId()));
	}

	@Test
	void databaseRejectsNonpositiveOptionPosition() {
		seed();

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"UPDATE vote_options SET position = 0 WHERE id = ?", option(CHESS_VOTE, 1).getId()));
	}

	@Test
	void rejectsVerificationForWrongUserPurposeOrOutcome() {
		seed();

		User alice = user(ALICE_EMAIL);
		User bob = user(BOB_EMAIL);
		Event chessEvent = event(CHESS_EVENT);
		Vote chessVote = vote(CHESS_VOTE);
		Instant checkIn = Instant.parse("2026-01-10T09:15:00Z");
		assertThrows(IllegalArgumentException.class, () -> new AttendanceRecord(chessEvent, alice,
				verification(bob, VerificationPurpose.EVENT_CHECK_IN, VerificationStatus.VALID), checkIn));
		assertThrows(IllegalArgumentException.class, () -> new AttendanceRecord(chessEvent, alice,
				verification(alice, VerificationPurpose.STUDENT_ELIGIBILITY, VerificationStatus.VALID), checkIn));
		assertThrows(IllegalArgumentException.class, () -> new AttendanceRecord(chessEvent, alice,
				verification(alice, VerificationPurpose.EVENT_CHECK_IN, VerificationStatus.INVALID), checkIn));
		assertThrows(IllegalArgumentException.class, () -> new VoteParticipation(chessVote, alice,
				verification(bob, VerificationPurpose.VOTING_ELIGIBILITY, VerificationStatus.VALID)));
		assertThrows(IllegalArgumentException.class, () -> new VoteParticipation(chessVote, alice,
				verification(alice, VerificationPurpose.STUDENT_ELIGIBILITY, VerificationStatus.VALID)));
		assertThrows(IllegalArgumentException.class, () -> new VoteParticipation(chessVote, alice,
				verification(alice, VerificationPurpose.VOTING_ELIGIBILITY, VerificationStatus.REVOKED)));
	}

	@Test
	void activityTablesContainOnlyWorkflowAndOutcomeReferences() {
		seed();

		// Explicit PostgreSQL column allowlists exclude raw credentials and provider payloads.
		assertEquals(Set.of("id", "slug", "society_id", "title", "description", "location", "starts_at", "ends_at",
				"capacity", "eligibility", "changed_at", "status"), columns("events"));
		assertEquals(Set.of("id", "user_id", "event_id", "status", "registered_at"), columns("event_registrations"));
		assertEquals(Set.of("id", "event_id", "user_id", "verification_result_id", "checked_in_at"),
				columns("attendance_records"));
		assertEquals(Set.of("id", "slug", "society_id", "title", "description", "opens_at", "closes_at",
				"eligibility_cutoff", "status", "eligible_voters", "eligible_counted_at", "eligible_count_unknown"),
				columns("votes"));
		assertEquals(Set.of("id", "vote_id", "label", "position"), columns("vote_options"));
		assertEquals(Set.of("id", "vote_id", "option_id"), columns("vote_ballots"));
		assertEquals(Set.of("id", "vote_id", "user_id", "verification_result_id"),
				columns("vote_participations"));
	}

	private void seed() {
		// The outer test transaction rolls back all fixture writes after each test.
		new DataSeeder(users, societies, memberships, roles, assignments, applications, verifications,
				activityDataSeeder, membershipHistory, java.time.Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), java.time.ZoneOffset.UTC))
				.run(new DefaultApplicationArguments(new String[0]));
		entityManager.flush();
		entityManager.clear();
	}

	private User user(String email) {
		return users.findByEmail(email).orElseThrow();
	}

	private Event event(String slug) {
		return events.findBySlug(slug).orElseThrow();
	}

	private Vote vote(String slug) {
		return votes.findBySlug(slug).orElseThrow();
	}

	private EventRegistration registration(String eventSlug, String email) {
		return registrations.findByEventIdAndUserId(event(eventSlug).getId(), user(email).getId()).orElseThrow();
	}

	private VoteOption option(String voteSlug, int position) {
		return options.findByVoteIdAndPosition(vote(voteSlug).getId(), position).orElseThrow();
	}

	private List<String> ballotLabels(String voteSlug) {
		return ballots.findAllByVoteId(vote(voteSlug).getId()).stream()
				.map(ballot -> ballot.getOption().getLabel()).sorted().toList();
	}

	private long verificationCount(VerificationPurpose purpose) {
		return verifications.findAll().stream().filter(result -> result.getVerificationPurpose() == purpose).count();
	}

	private void assertRegistration(String email, String eventSlug) {
		EventRegistration registration = registration(eventSlug, email);
		assertEquals(EventRegistrationStatus.REGISTERED, registration.getStatus());
		assertEquals(event(eventSlug).getId(), registration.getEvent().getId());
		assertEquals(user(email).getId(), registration.getUser().getId());
		assertTrue(registration.getRegisteredAt().isBefore(registration.getEvent().getStartsAt()));
	}

	private void assertOutcome(CredentialVerificationResult result, User user, VerificationPurpose purpose) {
		assertNotNull(result);
		assertEquals(user.getId(), result.getUser().getId());
		assertEquals(purpose, result.getVerificationPurpose());
		assertEquals(VerificationStatus.VALID, result.getVerificationStatus());
		assertNotNull(result.getVerifiedAt());
		assertNull(result.getApplication());
	}

	private CredentialVerificationResult verification(User user, VerificationPurpose purpose, VerificationStatus status) {
		return new CredentialVerificationResult(user, null, purpose, status, FIXTURE_TIME);
	}

	private Map<String, List<String>> persistedIdentities() {
		Map<String, List<String>> result = new LinkedHashMap<>();
		for (String table : List.of("events", "event_registrations", "attendance_records", "votes", "vote_options",
				"vote_ballots", "vote_participations", "credential_verification_results")) {
			result.put(table, jdbc.queryForList("SELECT id::text FROM " + table + " ORDER BY id", String.class));
		}
		return result;
	}

	private Set<String> columns(String table) {
		return Set.copyOf(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
				+ "WHERE table_schema = current_schema() AND table_name = ?", String.class, table));
	}
}
