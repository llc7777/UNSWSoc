package com.unswsoc.backend.config;

import java.time.Instant;
import java.time.Clock;
import java.time.temporal.ChronoUnit;
import java.util.Optional;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;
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
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@Profile("dev & !prod & !production")
@ConditionalOnProperty(prefix = "app.seed", name = "enabled", havingValue = "true")
public class DataSeeder implements ApplicationRunner {

	private static final Instant SEED_TIME = Instant.parse("2026-01-01T00:00:00Z");
	private static final Instant REVIEW_TIME = Instant.parse("2026-01-02T00:00:00Z");
	// 31 Dec 2030, 23:59:59 in Sydney (UTC+11), the end of a membership year as the portal shows it
	private static final Instant EXPIRY_TIME = Instant.parse("2030-12-31T12:59:59Z");

	private final UserRepository users;
	private final SocietyRepository societies;
	private final MembershipRepository memberships;
	private final RoleRepository roles;
	private final RoleAssignmentRepository roleAssignments;
	private final MembershipApplicationRepository applications;
	private final CredentialVerificationResultRepository verifications;
	private final ActivityDataSeeder activityDataSeeder;
	private final MembershipHistory history;
	private final Clock clock;

	public DataSeeder(UserRepository users, SocietyRepository societies,
			MembershipRepository memberships, RoleRepository roles,
			RoleAssignmentRepository roleAssignments, MembershipApplicationRepository applications,
			CredentialVerificationResultRepository verifications, ActivityDataSeeder activityDataSeeder,
			MembershipHistory history, Clock clock) {
		this.users = users;
		this.societies = societies;
		this.memberships = memberships;
		this.roles = roles;
		this.roleAssignments = roleAssignments;
		this.applications = applications;
		this.verifications = verifications;
		this.activityDataSeeder = activityDataSeeder;
		this.history = history;
		this.clock = clock;
	}

	@Override
	@Transactional
	public void run(ApplicationArguments arguments) {
		// Fictional zIDs, so each persona can sign in through the simulated wallet in test mode.
		User alice = seedUser("Alice", "alice.student@example.test", "z0000001");
		User bob = seedUser("Bob", "bob.student@example.test", "z0000002");
		User emma = seedUser("Emma", "emma.executive@example.test", "z0000003");
		User alex = seedUser("Alex", "alex.admin@example.test", "z0000004");
		User sam = seedUser("Sam", "sam.student@example.test", "z0000005");
		User priya = seedUser("Priya", "priya.student@example.test", "z0000006");

		Society chess = seedSociety("chess", "Chess Society", SocietyCategory.SPECIAL_INTEREST,
				SocietyStatus.APPROVED);
		Society coding = seedSociety("coding", "Coding Society", SocietyCategory.FACULTY,
				SocietyStatus.APPROVED);
		seedSociety("robotics", "Robotics Society", SocietyCategory.SPECIAL_INTEREST, SocietyStatus.PENDING);

		// One newly seeded membership is ready for the explicit renewal demonstration.
		seedMembership(alice, chess, clock.instant().plus(14, ChronoUnit.DAYS));
		Membership emmaMembership = seedMembership(emma, chess);
		seedMembership(bob, coding);
		seedPersonaRoles(alice, bob, emma, alex, sam, priya, chess, emmaMembership);

		Optional<MembershipApplication> aliceApplication = seedApplication(alice, coding,
				ApplicationStatus.PENDING, null);
		Optional<MembershipApplication> bobApplication = seedApplication(bob, chess,
				ApplicationStatus.REJECTED, emma);
		aliceApplication.ifPresent(this::seedVerification);
		bobApplication.ifPresent(this::seedVerification);
		// Pending applications to Chess, so Emma has something to review (H18CBANANA-11).
		seedApplication(sam, chess, ApplicationStatus.PENDING, null);
		seedApplication(priya, chess, ApplicationStatus.PENDING, null);
		activityDataSeeder.seed();
	}

	private User seedUser(String displayName, String email, String studentId) {
		User user = users.findByEmail(email)
				.orElseGet(() -> users.save(new User(displayName, email, UserStatus.ACTIVE)));
		// Never take a zID that already belongs to someone, e.g. an account created by signing in.
		if (user.getStudentId() == null && users.findByStudentId(studentId).isEmpty()) {
			user.linkStudentId(studentId);
		}
		return user;
	}

	private Society seedSociety(String slug, String name, SocietyCategory category, SocietyStatus status) {
		return societies.findBySlug(slug).orElseGet(() -> societies.save(new Society(slug, name,
				"Mock society for local development and demos.", category, status)));
	}

	private Membership seedMembership(User user, Society society) {
		return seedMembership(user, society, EXPIRY_TIME);
	}

	private Membership seedMembership(User user, Society society, Instant expiryTime) {
		// Existing lifecycle states remain authoritative across repeated seed runs.
		return memberships.findByUserIdAndSocietyId(user.getId(), society.getId())
				.orElseGet(() -> {
					Membership created = memberships.save(new Membership(user, society,
							MembershipStatus.ACTIVE, SEED_TIME, expiryTime));
					history.joined(created);
					return created;
				});
	}

	private void seedPersonaRoles(User alice, User bob, User emma, User alex, User sam, User priya,
			Society chess, Membership emmaMembership) {
		Role student = seedRole(RoleName.STUDENT);
		Role executive = seedRole(RoleName.EXECUTIVE);
		Role admin = seedRole(RoleName.ADMIN);
		seedRoleAssignment(alice, student, null);
		seedRoleAssignment(bob, student, null);
		seedRoleAssignment(emma, student, null);
		seedRoleAssignment(sam, student, null);
		seedRoleAssignment(priya, student, null);
		seedRoleAssignment(alex, admin, null);
		// A revoked or expired membership must not regain executive privileges through seeding.
		if (emmaMembership.getStatus() == MembershipStatus.ACTIVE) {
			seedRoleAssignment(emma, executive, chess, "President");
		}
	}

	private Role seedRole(RoleName name) {
		return roles.findById(name).orElseGet(() -> roles.save(new Role(name)));
	}

	private void seedRoleAssignment(User user, Role role, Society society) {
		seedRoleAssignment(user, role, society, null);
	}

	private void seedRoleAssignment(User user, Role role, Society society, String title) {
		Optional<RoleAssignment> existing = society == null
				? roleAssignments.findByUserIdAndRoleNameAndSocietyIsNull(user.getId(), role.getName())
				: roleAssignments.findByUserIdAndRoleNameAndSocietyId(user.getId(), role.getName(),
						society.getId());
		if (existing.isEmpty()) {
			roleAssignments.save(new RoleAssignment(user, role, society, title));
		}
	}

	private Optional<MembershipApplication> seedApplication(User applicant, Society society,
			ApplicationStatus status, User reviewedBy) {
		Optional<MembershipApplication> existing = applications
				.findFirstByApplicantIdAndSocietyIdOrderByAppliedAtAsc(applicant.getId(), society.getId());
		if (existing.isPresent()) {
			return existing;
		}
		if (memberships.findByUserIdAndSocietyId(applicant.getId(), society.getId())
				.filter(membership -> membership.getStatus() == MembershipStatus.ACTIVE).isPresent()) {
			return Optional.empty();
		}
		Instant reviewedAt = status == ApplicationStatus.PENDING ? null : REVIEW_TIME;
		return Optional.of(applications.save(new MembershipApplication(applicant, society, status,
				SEED_TIME, reviewedAt, reviewedBy)));
	}

	private void seedVerification(MembershipApplication application) {
		VerificationPurpose purpose = VerificationPurpose.STUDENT_ELIGIBILITY;
		if (verifications.findFirstByApplicationIdAndVerificationPurpose(application.getId(), purpose)
				.isEmpty()) {
			// Store a mock outcome only; no credential, presentation or token is generated.
			verifications.save(new CredentialVerificationResult(application.getApplicant(), application,
					purpose, VerificationStatus.VALID, SEED_TIME));
		}
	}
}
