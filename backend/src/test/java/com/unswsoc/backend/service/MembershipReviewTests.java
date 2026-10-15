package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.entity.ApplicationStatus;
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
import com.unswsoc.backend.exception.ApplicationAlreadyDecidedException;
import com.unswsoc.backend.exception.ApplicationNotFoundException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.security.access.AccessDeniedException;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(MembershipReviewService.class)
class MembershipReviewTests {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	/** 31 Dec 2026, 23:59:59 in Sydney (UTC+11). */
	private static final Instant END_OF_YEAR = Instant.parse("2026-12-31T12:59:59Z");

	@TestConfiguration
	static class FixedClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}
	}

	@Autowired
	private MembershipReviewService reviews;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository roleAssignments;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private MembershipApplicationRepository applications;

	private Society society;
	private Society otherSociety;
	private User exec;
	private User otherExec;
	private User applicant;

	@BeforeEach
	void societiesAndExecutives() {
		society = society("review-hiking", "Review Hiking Club");
		otherSociety = society("review-chess", "Review Chess Club");
		exec = user("Hiking Exec");
		otherExec = user("Chess Exec");
		executive(exec, society);
		executive(otherExec, otherSociety);
		applicant = user("Jamie Chen");
	}

	@Test
	void executiveSeesOnlyTheirSocietysPendingApplicationsOldestFirst() {
		MembershipApplication newer = apply(applicant, society, NOW.minus(Duration.ofHours(1)));
		MembershipApplication older = apply(user("Older Applicant"), society, NOW.minus(Duration.ofDays(2)));
		apply(user("Chess Applicant"), otherSociety, NOW.minus(Duration.ofDays(1)));
		MembershipApplication decided = apply(user("Rejected Applicant"), society, NOW.minus(Duration.ofDays(3)));
		reviews.reject(exec.getId(), society.getId(), decided.getId());

		assertThat(reviews.pendingApplications(exec.getId(), society.getId()))
				.extracting(MembershipApplication::getId)
				.containsExactly(older.getId(), newer.getId());
	}

	@Test
	void executiveSeesTheirSocietiesWithPendingCounts() {
		apply(applicant, society, NOW.minus(Duration.ofDays(1)));
		apply(user("Second Applicant"), society, NOW.minus(Duration.ofDays(2)));
		MembershipApplication decided = apply(user("Decided Applicant"), society, NOW.minus(Duration.ofDays(3)));
		reviews.reject(exec.getId(), society.getId(), decided.getId());
		executive(exec, otherSociety);

		assertThat(reviews.executiveSocieties(exec.getId()))
				.containsExactly(
						new ExecutiveSocietyResponse(otherSociety.getId(), "Review Chess Club", 0),
						new ExecutiveSocietyResponse(society.getId(), "Review Hiking Club", 2));
	}

	@Test
	void studentWhoIsNotAnExecutiveHasNoSocieties() {
		memberships.save(new Membership(applicant, society, MembershipStatus.ACTIVE, NOW, NOW.plus(Duration.ofDays(30))));

		assertThat(reviews.executiveSocieties(applicant.getId())).isEmpty();
	}

	@Test
	void executiveSeesTheSocietysMembersNewestFirst() {
		User older = user("Older Member");
		memberships.save(new Membership(older, society, MembershipStatus.ACTIVE, NOW.minus(Duration.ofDays(60)), END_OF_YEAR));
		memberships.save(new Membership(applicant, society, MembershipStatus.ACTIVE, NOW.minus(Duration.ofDays(10)), END_OF_YEAR));
		memberships.save(new Membership(user("Chess Member"), otherSociety, MembershipStatus.ACTIVE, NOW, END_OF_YEAR));

		assertThat(reviews.members(exec.getId(), society.getId()))
				.extracting(m -> m.getUser().getDisplayName())
				.containsExactly("Jamie Chen", "Older Member");
		assertThatThrownBy(() -> reviews.members(otherExec.getId(), society.getId()))
				.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void membershipsRunToTheEndOfTheCalendarYear() {
		assertThat(MembershipReviewService.endOfYear(Instant.parse("2026-01-01T00:00:00Z"))).isEqualTo(END_OF_YEAR);
		// 31 Dec 2026 23:30 in Sydney is already 2026-12-31T12:30Z: still this year
		assertThat(MembershipReviewService.endOfYear(Instant.parse("2026-12-31T12:30:00Z"))).isEqualTo(END_OF_YEAR);
		// 1 Jan 2027 00:30 in Sydney is 2026-12-31T13:30Z: next year
		assertThat(MembershipReviewService.endOfYear(Instant.parse("2026-12-31T13:30:00Z")))
				.isEqualTo(Instant.parse("2027-12-31T12:59:59Z"));
	}

	@Test
	void approvingGivesAnActiveMembershipForOneTerm() {
		MembershipApplication application = apply(applicant, society, NOW.minus(Duration.ofDays(1)));

		Membership membership = reviews.approve(exec.getId(), society.getId(), application.getId());
		memberships.flush(); // runs the database checks on both rows

		assertThat(membership.getId()).isNotNull();
		assertThat(membership.getUser().getId()).isEqualTo(applicant.getId());
		assertThat(membership.getSociety().getId()).isEqualTo(society.getId());
		assertThat(membership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(membership.getJoinedAt()).isEqualTo(NOW);
		assertThat(membership.getExpiresAt()).isEqualTo(END_OF_YEAR);
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.APPROVED);
		assertThat(application.getReviewedBy().getId()).isEqualTo(exec.getId());
		assertThat(application.getReviewedAt()).isEqualTo(NOW);
	}

	@Test
	void approvingAReturningMemberRenewsTheirExistingMembership() {
		Membership lapsed = memberships.save(new Membership(applicant, society, MembershipStatus.EXPIRED,
				NOW.minus(Duration.ofDays(400)), NOW.minus(Duration.ofDays(35))));
		MembershipApplication application = apply(applicant, society, NOW.minus(Duration.ofDays(1)));

		Membership renewed = reviews.approve(exec.getId(), society.getId(), application.getId());
		memberships.flush();

		assertThat(renewed.getId()).isEqualTo(lapsed.getId());
		assertThat(renewed.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(renewed.getJoinedAt()).isEqualTo(NOW);
		assertThat(renewed.getExpiresAt()).isEqualTo(END_OF_YEAR);
	}

	@Test
	void rejectingRecordsTheReviewWithoutCreatingAMembership() {
		MembershipApplication application = apply(applicant, society, NOW.minus(Duration.ofDays(1)));

		reviews.reject(exec.getId(), society.getId(), application.getId());
		applications.flush();

		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
		assertThat(application.getReviewedBy().getId()).isEqualTo(exec.getId());
		assertThat(memberships.findByUserIdAndSocietyId(applicant.getId(), society.getId())).isEmpty();
	}

	@Test
	void executiveOfAnotherSocietyCannotViewOrDecide() {
		MembershipApplication application = apply(applicant, society, NOW.minus(Duration.ofDays(1)));

		assertThatThrownBy(() -> reviews.pendingApplications(otherExec.getId(), society.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> reviews.approve(otherExec.getId(), society.getId(), application.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> reviews.reject(otherExec.getId(), society.getId(), application.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.PENDING);
	}

	@Test
	void ordinaryMemberCannotView() {
		User member = user("Ordinary Member");
		memberships.save(new Membership(member, society, MembershipStatus.ACTIVE, NOW, NOW.plus(Duration.ofDays(30))));

		assertThatThrownBy(() -> reviews.pendingApplications(member.getId(), society.getId()))
				.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void applicationFromAnotherSocietyIsNotFoundThroughThisSociety() {
		MembershipApplication elsewhere = apply(applicant, otherSociety, NOW.minus(Duration.ofDays(1)));

		assertThatThrownBy(() -> reviews.approve(exec.getId(), society.getId(), elsewhere.getId()))
				.isInstanceOf(ApplicationNotFoundException.class);
		assertThat(elsewhere.getStatus()).isEqualTo(ApplicationStatus.PENDING);
	}

	@Test
	void unknownApplicationIsNotFound() {
		assertThatThrownBy(() -> reviews.reject(exec.getId(), society.getId(), UUID.randomUUID()))
				.isInstanceOf(ApplicationNotFoundException.class);
	}

	@Test
	void decidedApplicationCannotBeDecidedAgain() {
		MembershipApplication application = apply(applicant, society, NOW.minus(Duration.ofDays(1)));
		reviews.reject(exec.getId(), society.getId(), application.getId());

		assertThatThrownBy(() -> reviews.approve(exec.getId(), society.getId(), application.getId()))
				.isInstanceOf(ApplicationAlreadyDecidedException.class);
		assertThatThrownBy(() -> reviews.reject(exec.getId(), society.getId(), application.getId()))
				.isInstanceOf(ApplicationAlreadyDecidedException.class);
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
		assertThat(memberships.findByUserIdAndSocietyId(applicant.getId(), society.getId())).isEmpty();
	}

	private User user(String displayName) {
		String email = displayName.toLowerCase().replace(' ', '.') + "@review.test";
		return users.save(new User(displayName, email, UserStatus.ACTIVE));
	}

	private Society society(String slug, String name) {
		return societies.save(new Society(slug, name, "About " + name, SocietyStatus.APPROVED));
	}

	private void executive(User user, Society of) {
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		roleAssignments.save(new RoleAssignment(user, role, of));
	}

	private MembershipApplication apply(User who, Society to, Instant appliedAt) {
		return applications.save(new MembershipApplication(who, to, ApplicationStatus.PENDING, appliedAt, null, null));
	}
}
