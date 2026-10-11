package com.unswsoc.backend.membership;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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
class MembershipReviewServiceTest {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	private static final long SOCIETY = 1L;
	private static final long OTHER_SOCIETY = 2L;
	private static final long EXEC = 100L;
	private static final long OTHER_EXEC = 101L;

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
	private MembershipRepository memberships;

	@Autowired
	private MembershipApplicationRepository applications;

	@BeforeEach
	void executives() {
		executive(SOCIETY, EXEC, NOW.plus(Duration.ofDays(30)));
		executive(OTHER_SOCIETY, OTHER_EXEC, NOW.plus(Duration.ofDays(30)));
	}

	@Test
	void executiveSeesOnlyTheirSocietysPendingApplicationsOldestFirst() {
		MembershipApplication newer = apply(SOCIETY, 10L, "Newer Applicant", NOW.minus(Duration.ofHours(1)));
		MembershipApplication older = apply(SOCIETY, 11L, "Older Applicant", NOW.minus(Duration.ofDays(2)));
		apply(OTHER_SOCIETY, 12L, "Other Society Applicant", NOW.minus(Duration.ofDays(1)));
		MembershipApplication decided = apply(SOCIETY, 13L, "Already Rejected", NOW.minus(Duration.ofDays(3)));
		reviews.reject(EXEC, SOCIETY, decided.getId());

		assertThat(reviews.pendingApplications(EXEC, SOCIETY))
				.extracting(MembershipApplication::getId)
				.containsExactly(older.getId(), newer.getId());
	}

	@Test
	void approvingGivesAnActiveMembershipForOneTerm() {
		MembershipApplication application = apply(SOCIETY, 10L, "Applicant", NOW.minus(Duration.ofDays(1)));

		Membership membership = reviews.approve(EXEC, SOCIETY, application.getId());

		assertThat(membership.getId()).isNotNull();
		assertThat(membership.getSocietyId()).isEqualTo(SOCIETY);
		assertThat(membership.getUserId()).isEqualTo(10L);
		assertThat(membership.getRole()).isEqualTo(MembershipRole.MEMBER);
		assertThat(membership.getStartedAt()).isEqualTo(NOW);
		assertThat(membership.getExpiresAt()).isEqualTo(NOW.plus(MembershipReviewService.MEMBERSHIP_TERM));
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.APPROVED);
		assertThat(application.getDecidedBy()).isEqualTo(EXEC);
		assertThat(application.getDecidedAt()).isEqualTo(NOW);
	}

	@Test
	void approvingAReturningMemberReusesTheirExistingMembership() {
		Membership lapsed = memberships.save(new Membership(
				SOCIETY, 10L, MembershipRole.MEMBER, NOW.minus(Duration.ofDays(400)), NOW.minus(Duration.ofDays(35))));
		MembershipApplication application = apply(SOCIETY, 10L, "Returning Member", NOW.minus(Duration.ofDays(1)));

		Membership rejoined = reviews.approve(EXEC, SOCIETY, application.getId());

		assertThat(rejoined.getId()).isEqualTo(lapsed.getId());
		assertThat(rejoined.getStartedAt()).isEqualTo(NOW);
		assertThat(rejoined.getExpiresAt()).isEqualTo(NOW.plus(MembershipReviewService.MEMBERSHIP_TERM));
		assertThat(memberships.findAll()).filteredOn(m -> m.getUserId() == 10L).hasSize(1);
	}

	@Test
	void lapsedExecutiveRejoinsAsAnOrdinaryMember() {
		executive(SOCIETY, 20L, NOW.minus(Duration.ofDays(10)));
		MembershipApplication application = apply(SOCIETY, 20L, "Former Executive", NOW.minus(Duration.ofDays(1)));

		Membership rejoined = reviews.approve(EXEC, SOCIETY, application.getId());

		assertThat(rejoined.getRole()).isEqualTo(MembershipRole.MEMBER);
		assertThat(rejoined.getExpiresAt()).isEqualTo(NOW.plus(MembershipReviewService.MEMBERSHIP_TERM));
	}

	@Test
	void rejectingMarksTheApplicationWithoutCreatingAMembership() {
		MembershipApplication application = apply(SOCIETY, 10L, "Applicant", NOW.minus(Duration.ofDays(1)));

		reviews.reject(EXEC, SOCIETY, application.getId());

		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
		assertThat(application.getDecidedBy()).isEqualTo(EXEC);
		assertThat(memberships.findBySocietyIdAndUserId(SOCIETY, 10L)).isEmpty();
	}

	@Test
	void executiveOfAnotherSocietyCannotViewOrDecide() {
		MembershipApplication application = apply(SOCIETY, 10L, "Applicant", NOW.minus(Duration.ofDays(1)));

		assertThatThrownBy(() -> reviews.pendingApplications(OTHER_EXEC, SOCIETY))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> reviews.approve(OTHER_EXEC, SOCIETY, application.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> reviews.reject(OTHER_EXEC, SOCIETY, application.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.PENDING);
	}

	@Test
	void ordinaryMemberCannotView() {
		memberships.save(new Membership(SOCIETY, 50L, MembershipRole.MEMBER, NOW, NOW.plus(Duration.ofDays(30))));

		assertThatThrownBy(() -> reviews.pendingApplications(50L, SOCIETY))
				.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void executiveWhoseMembershipExpiredCannotView() {
		executive(SOCIETY, 60L, NOW.minus(Duration.ofSeconds(1)));

		assertThatThrownBy(() -> reviews.pendingApplications(60L, SOCIETY))
				.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void applicationFromAnotherSocietyIsNotFoundThroughThisSociety() {
		MembershipApplication elsewhere = apply(OTHER_SOCIETY, 10L, "Applicant", NOW.minus(Duration.ofDays(1)));

		assertThatThrownBy(() -> reviews.approve(EXEC, SOCIETY, elsewhere.getId()))
				.isInstanceOf(ApplicationNotFoundException.class);
		assertThat(elsewhere.getStatus()).isEqualTo(ApplicationStatus.PENDING);
	}

	@Test
	void unknownApplicationIsNotFound() {
		assertThatThrownBy(() -> reviews.reject(EXEC, SOCIETY, Long.MAX_VALUE))
				.isInstanceOf(ApplicationNotFoundException.class);
	}

	@Test
	void decidedApplicationCannotBeDecidedAgain() {
		MembershipApplication application = apply(SOCIETY, 10L, "Applicant", NOW.minus(Duration.ofDays(1)));
		reviews.reject(EXEC, SOCIETY, application.getId());

		assertThatThrownBy(() -> reviews.approve(EXEC, SOCIETY, application.getId()))
				.isInstanceOf(ApplicationAlreadyDecidedException.class);
		assertThatThrownBy(() -> reviews.reject(EXEC, SOCIETY, application.getId()))
				.isInstanceOf(ApplicationAlreadyDecidedException.class);
		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
		assertThat(memberships.findBySocietyIdAndUserId(SOCIETY, 10L)).isEmpty();
	}

	private void executive(long societyId, long userId, Instant expiresAt) {
		memberships.save(new Membership(
				societyId, userId, MembershipRole.EXECUTIVE, expiresAt.minus(Duration.ofDays(365)), expiresAt));
	}

	private MembershipApplication apply(long societyId, long applicantId, String displayName, Instant appliedAt) {
		return applications.save(new MembershipApplication(societyId, applicantId, displayName, appliedAt));
	}
}
