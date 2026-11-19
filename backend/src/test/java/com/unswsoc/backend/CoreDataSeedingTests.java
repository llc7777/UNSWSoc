package com.unswsoc.backend;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import com.unswsoc.backend.config.ActivityDataSeeder;
import com.unswsoc.backend.config.DataSeeder;
import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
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
class CoreDataSeedingTests {

	private static final String ALICE_EMAIL = "alice.student@example.test";
	private static final String BOB_EMAIL = "bob.student@example.test";
	private static final String EMMA_EMAIL = "emma.executive@example.test";
	private static final String ALEX_EMAIL = "alex.admin@example.test";
	private static final String SAM_EMAIL = "sam.student@example.test";
	private static final String PRIYA_EMAIL = "priya.student@example.test";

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
	private EntityManager entityManager;
	@Autowired
	private JdbcTemplate jdbc;

	@Test
	void aliceCanDemonstrateRenewalWithoutResettingHerTermOnARepeatedSeed() throws Exception {
		seed();
		Membership alice = memberships.findByUserIdAndSocietyId(user(ALICE_EMAIL).getId(), society("chess").getId())
				.orElseThrow();
		assertEquals(Instant.parse("2026-11-18T00:00:00Z"), alice.getExpiresAt());
		assertNull(alice.getCurrentIssuanceId());
		Instant newExpiry = Instant.parse("2027-11-04T00:00:00Z");
		UUID newReference = UUID.randomUUID();
		alice.activateRenewal(newExpiry, newReference, "simulated-successor", Instant.parse("2026-11-04T00:00:00Z"));
		memberships.saveAndFlush(alice);

		seed();

		Membership preserved = memberships.findById(alice.getId()).orElseThrow();
		assertEquals(newExpiry, preserved.getExpiresAt());
		assertEquals(newReference, preserved.getEffectiveCredentialReference());
	}

	@Test
	void createsAllMockPersonasAndSocieties() throws Exception {
		seed();

		assertEquals("Alice", user(ALICE_EMAIL).getDisplayName());
		assertEquals("Bob", user(BOB_EMAIL).getDisplayName());
		assertEquals("Emma", user(EMMA_EMAIL).getDisplayName());
		assertEquals("Alex", user(ALEX_EMAIL).getDisplayName());
		assertEquals(SocietyStatus.APPROVED, society("chess").getStatus());
		assertEquals(SocietyStatus.APPROVED, society("coding").getStatus());
		assertEquals(SocietyStatus.PENDING, society("robotics").getStatus());
		for (RoleName name : RoleName.values()) {
			assertTrue(roles.existsById(name));
		}
		assertNotNull(user(ALICE_EMAIL).getCreatedAt());
		assertNotNull(user(ALICE_EMAIL).getUpdatedAt());
		assertNotNull(society("chess").getCreatedAt());
		assertNotNull(society("chess").getUpdatedAt());
	}

	@Test
	void distinguishesGlobalRolesFromSocietyExecutiveAuthority() throws Exception {
		seed();

		assertGlobalRole(user(ALICE_EMAIL), RoleName.STUDENT);
		assertGlobalRole(user(BOB_EMAIL), RoleName.STUDENT);
		assertGlobalRole(user(EMMA_EMAIL), RoleName.STUDENT);
		assertGlobalRole(user(ALEX_EMAIL), RoleName.ADMIN);
		RoleAssignment executive = assignments.findByUserIdAndRoleNameAndSocietyId(
				user(EMMA_EMAIL).getId(), RoleName.EXECUTIVE, society("chess").getId()).orElseThrow();
		assertEquals(user(EMMA_EMAIL).getId(), executive.getUser().getId());
		assertEquals(RoleName.EXECUTIVE, executive.getRole().getName());
		assertEquals(society("chess").getId(), executive.getSociety().getId());
		assertTrue(assignments.findByUserIdAndRoleNameAndSocietyId(
				user(EMMA_EMAIL).getId(), RoleName.EXECUTIVE, society("coding").getId()).isEmpty());
		assertTrue(assignments.findByUserIdAndRoleNameAndSocietyIsNull(
				user(EMMA_EMAIL).getId(), RoleName.EXECUTIVE).isEmpty());
	}

	@Test
	void givesEveryPersonaAZidForTestModeSignIn() throws Exception {
		seed();

		assertEquals("z0000001", user(ALICE_EMAIL).getStudentId());
		assertEquals("z0000002", user(BOB_EMAIL).getStudentId());
		assertEquals("z0000003", user(EMMA_EMAIL).getStudentId());
		assertEquals("z0000004", user(ALEX_EMAIL).getStudentId());
		assertEquals("z0000005", user(SAM_EMAIL).getStudentId());
		assertEquals("z0000006", user(PRIYA_EMAIL).getStudentId());
	}

	@Test
	void givesChessPendingApplicationsForItsExecutiveToReview() throws Exception {
		seed();

		for (String applicant : List.of(SAM_EMAIL, PRIYA_EMAIL)) {
			MembershipApplication pending = application(applicant, "chess");
			assertEquals(ApplicationStatus.PENDING, pending.getStatus());
			assertNull(pending.getReviewedBy());
			assertTrue(memberships.findByUserIdAndSocietyId(user(applicant).getId(), society("chess").getId())
					.isEmpty());
			assertGlobalRole(user(applicant), RoleName.STUDENT);
		}
	}

	@Test
	void neverTakesAZidThatAlreadyBelongsToAnotherAccount() throws Exception {
		User signedInFirst = users.save(User.forStudentId("z0000003"));

		seed();
		seed();

		assertEquals("z0000003", users.findById(signedInFirst.getId()).orElseThrow().getStudentId());
		assertNull(user(EMMA_EMAIL).getStudentId());
	}

	@Test
	void storesMembershipsSeparatelyFromPendingAndRejectedApplications() throws Exception {
		seed();

		assertActiveMembership(ALICE_EMAIL, "chess");
		assertActiveMembership(EMMA_EMAIL, "chess");
		assertActiveMembership(BOB_EMAIL, "coding");
		MembershipApplication pending = application(ALICE_EMAIL, "coding");
		assertEquals(ApplicationStatus.PENDING, pending.getStatus());
		assertNull(pending.getReviewedAt());
		assertNull(pending.getReviewedBy());
		assertNotNull(pending.getAppliedAt());
		MembershipApplication rejected = application(BOB_EMAIL, "chess");
		assertEquals(ApplicationStatus.REJECTED, rejected.getStatus());
		assertEquals(user(EMMA_EMAIL).getId(), rejected.getReviewedBy().getId());
		assertFalse(rejected.getReviewedAt().isBefore(rejected.getAppliedAt()));
		assertTrue(memberships.findByUserIdAndSocietyId(
				pending.getApplicant().getId(), pending.getSociety().getId()).isEmpty());
		assertTrue(memberships.findByUserIdAndSocietyId(
				rejected.getApplicant().getId(), rejected.getSociety().getId()).isEmpty());
	}

	@Test
	void repeatedSeedPreservesRowCountsAndIdentities() throws Exception {
		seed();
		Map<String, List<String>> firstRun = persistedIdentities();

		seed();

		assertEquals(firstRun, persistedIdentities());
	}

	@Test
	void fillsPartialSeedWithoutOverwritingExistingOrUnrelatedUsers() throws Exception {
		User existing = users.findByEmail(ALICE_EMAIL).orElseGet(() -> users.save(
				new User("Existing Alice", ALICE_EMAIL, UserStatus.SUSPENDED)));
		UUID existingId = existing.getId();
		String existingName = existing.getDisplayName();
		UserStatus existingStatus = existing.getStatus();
		User unrelated = users.save(new User("Unrelated Fixture", "fixture.integration@example.test",
				UserStatus.ACTIVE));
		UUID unrelatedId = unrelated.getId();

		seed();

		assertEquals(existingId, user(ALICE_EMAIL).getId());
		assertEquals(existingName, user(ALICE_EMAIL).getDisplayName());
		assertEquals(existingStatus, user(ALICE_EMAIL).getStatus());
		assertEquals(unrelatedId, user("fixture.integration@example.test").getId());
		assertEquals("Unrelated Fixture", user("fixture.integration@example.test").getDisplayName());
		assertNotNull(user(BOB_EMAIL));
		assertNotNull(user(EMMA_EMAIL));
		assertNotNull(user(ALEX_EMAIL));
		assertActiveMembership(EMMA_EMAIL, "chess");
		assertEquals(ApplicationStatus.PENDING, application(ALICE_EMAIL, "coding").getStatus());
	}

	@Test
	void doesNotCreateApplicationForAnExistingActiveMembership() throws Exception {
		User alice = users.findByEmail(ALICE_EMAIL).orElseGet(() -> users.save(
				new User("Alice", ALICE_EMAIL, UserStatus.ACTIVE)));
		Society coding = societies.findBySlug("coding").orElseGet(() -> societies.save(new Society(
				"coding", "Coding Society", "Existing test society.", SocietyStatus.APPROVED)));
		memberships.saveAndFlush(new Membership(alice, coding, MembershipStatus.ACTIVE,
				Instant.parse("2026-01-01T00:00:00Z"), null));

		seed();

		assertTrue(applications.findFirstByApplicantIdAndSocietyIdOrderByAppliedAtAsc(alice.getId(), coding.getId())
				.isEmpty());
		assertTrue(verifications.findAllByUserId(alice.getId()).stream()
				.noneMatch(result -> result.getVerificationPurpose() == VerificationPurpose.STUDENT_ELIGIBILITY));
		assertEquals(MembershipStatus.ACTIVE,
				memberships.findByUserIdAndSocietyId(alice.getId(), coding.getId()).orElseThrow().getStatus());
	}

	@Test
	void doesNotRestoreExecutiveAssignmentForExistingRevokedMembership() throws Exception {
		User emma = users.findByEmail(EMMA_EMAIL).orElseGet(() -> users.save(
				new User("Emma", EMMA_EMAIL, UserStatus.ACTIVE)));
		Society chess = societies.findBySlug("chess").orElseGet(() -> societies.save(new Society(
				"chess", "Chess Society", "Existing test society.", SocietyStatus.APPROVED)));
		memberships.saveAndFlush(new Membership(emma, chess, MembershipStatus.REVOKED,
				Instant.parse("2026-01-01T00:00:00Z"), null));

		seed();

		assertEquals(MembershipStatus.REVOKED,
				memberships.findByUserIdAndSocietyId(emma.getId(), chess.getId()).orElseThrow().getStatus());
		assertTrue(assignments.findByUserIdAndRoleNameAndSocietyId(
				emma.getId(), RoleName.EXECUTIVE, chess.getId()).isEmpty());
		assertGlobalRole(user(EMMA_EMAIL), RoleName.STUDENT);
		for (String table : List.of("event_registrations", "attendance_records", "vote_participations")) {
			assertEquals(0L, jdbc.queryForObject("SELECT count(*) FROM " + table + " WHERE user_id = ?",
					Long.class, emma.getId()));
		}
	}

	@Test
	void persistsOnlyMinimalCredentialResultsInSeparateTable() throws Exception {
		seed();

		for (MembershipApplication application : List.of(application(ALICE_EMAIL, "coding"),
				application(BOB_EMAIL, "chess"))) {
			CredentialVerificationResult result = verifications.findFirstByApplicationIdAndVerificationPurpose(
					application.getId(), VerificationPurpose.STUDENT_ELIGIBILITY).orElseThrow();
			assertEquals(application.getApplicant().getId(), result.getUser().getId());
			assertEquals(application.getId(), result.getApplication().getId());
			assertEquals(VerificationStatus.VALID, result.getVerificationStatus());
			assertNotNull(result.getVerifiedAt());
		}
		// Allowlists check the actual PostgreSQL schema, including absence of raw credential fields.
		assertEquals(Set.of("id", "applicant_id", "society_id", "status", "applied_at", "reviewed_at",
				"reviewed_by_id"), columns("membership_applications"));
		assertEquals(Set.of("id", "user_id", "application_id", "verification_purpose",
				"verification_status", "verified_at"), columns("credential_verification_results"));
	}

	@Test
	void rejectsDuplicateGlobalRoleEvenWithNullSocietyScope() throws Exception {
		seed();

		RoleAssignment duplicate = new RoleAssignment(user(ALICE_EMAIL), role(RoleName.STUDENT), null);
		assertThrows(DataIntegrityViolationException.class, () -> assignments.saveAndFlush(duplicate));
	}

	@Test
	void rejectsDuplicateSocietyExecutiveRole() throws Exception {
		seed();

		RoleAssignment duplicate = new RoleAssignment(user(EMMA_EMAIL), role(RoleName.EXECUTIVE), society("chess"));
		assertThrows(DataIntegrityViolationException.class, () -> assignments.saveAndFlush(duplicate));
	}

	@Test
	void rejectsDuplicateMembershipForUserAndSociety() throws Exception {
		seed();

		Membership duplicate = new Membership(user(ALICE_EMAIL), society("chess"), MembershipStatus.ACTIVE,
				Instant.parse("2026-01-01T00:00:00Z"), null);
		assertThrows(DataIntegrityViolationException.class, () -> memberships.saveAndFlush(duplicate));
	}

	@Test
	void rejectsDuplicateApplicationForApplicantAndSociety() throws Exception {
		seed();

		MembershipApplication duplicate = new MembershipApplication(user(ALICE_EMAIL), society("coding"),
				ApplicationStatus.PENDING, Instant.parse("2026-01-01T00:00:00Z"), null, null);
		assertThrows(DataIntegrityViolationException.class, () -> applications.saveAndFlush(duplicate));
	}

	@Test
	void databaseRejectsGlobalExecutiveScope() throws Exception {
		seed();

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"INSERT INTO role_assignments (id, user_id, role_name, society_id) VALUES (?, ?, ?, ?)",
				UUID.randomUUID(), user(BOB_EMAIL).getId(), "EXECUTIVE", null));
	}

	@Test
	void rejectsInvalidRoleScopesAndCredentialApplicantMismatch() throws Exception {
		seed();

		assertThrows(IllegalArgumentException.class,
				() -> new RoleAssignment(user(EMMA_EMAIL), role(RoleName.EXECUTIVE), null));
		assertThrows(IllegalArgumentException.class,
				() -> new RoleAssignment(user(ALEX_EMAIL), role(RoleName.ADMIN), society("chess")));
		assertThrows(IllegalArgumentException.class,
				() -> new RoleAssignment(user(ALICE_EMAIL), role(RoleName.STUDENT), society("chess")));
		assertThrows(IllegalArgumentException.class, () -> new CredentialVerificationResult(user(BOB_EMAIL),
				application(ALICE_EMAIL, "coding"), VerificationPurpose.STUDENT_ELIGIBILITY,
				VerificationStatus.VALID, Instant.parse("2026-01-01T00:00:00Z")));
	}

	private void seed() throws Exception {
		// Manual execution stays inside the test transaction, so fixture writes always roll back.
		new DataSeeder(users, societies, memberships, roles, assignments, applications, verifications,
				activityDataSeeder, membershipHistory, java.time.Clock.fixed(Instant.parse("2026-11-04T00:00:00Z"), java.time.ZoneOffset.UTC))
				.run(new DefaultApplicationArguments(new String[0]));
		entityManager.flush();
		entityManager.clear();
	}

	private User user(String email) {
		return users.findByEmail(email).orElseThrow();
	}

	private Society society(String slug) {
		return societies.findBySlug(slug).orElseThrow();
	}

	private Role role(RoleName name) {
		return roles.findById(name).orElseThrow();
	}

	private MembershipApplication application(String email, String slug) {
		return applications.findFirstByApplicantIdAndSocietyIdOrderByAppliedAtAsc(user(email).getId(),
				society(slug).getId()).orElseThrow();
	}

	private void assertGlobalRole(User user, RoleName roleName) {
		RoleAssignment assignment = assignments.findByUserIdAndRoleNameAndSocietyIsNull(
				user.getId(), roleName).orElseThrow();
		assertEquals(user.getId(), assignment.getUser().getId());
		assertEquals(roleName, assignment.getRole().getName());
		assertNull(assignment.getSociety());
	}

	private void assertActiveMembership(String email, String slug) {
		Membership membership = memberships.findByUserIdAndSocietyId(
				user(email).getId(), society(slug).getId()).orElseThrow();
		assertEquals(user(email).getId(), membership.getUser().getId());
		assertEquals(society(slug).getId(), membership.getSociety().getId());
		assertEquals(MembershipStatus.ACTIVE, membership.getStatus());
		assertNotNull(membership.getJoinedAt());
		assertTrue(membership.getExpiresAt().isAfter(membership.getJoinedAt()));
	}

	private Map<String, List<String>> persistedIdentities() {
		Map<String, List<String>> result = new LinkedHashMap<>();
		for (String table : List.of("users", "societies", "memberships", "role_assignments",
				"membership_applications", "credential_verification_results", "events", "event_registrations",
				"attendance_records", "votes", "vote_options", "vote_ballots", "vote_participations")) {
			result.put(table, jdbc.queryForList("SELECT id::text FROM " + table + " ORDER BY id", String.class));
		}
		result.put("roles", jdbc.queryForList("SELECT name FROM roles ORDER BY name", String.class));
		return result;
	}

	private Set<String> columns(String table) {
		return Set.copyOf(jdbc.queryForList("SELECT column_name FROM information_schema.columns "
				+ "WHERE table_schema = current_schema() AND table_name = ?", String.class, table));
	}
}
