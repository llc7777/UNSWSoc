package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.entity.MembershipIssuanceJobStatus;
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
import com.unswsoc.backend.exception.CannotRevokeOwnMembershipException;
import com.unswsoc.backend.exception.ExecutiveRoleConflictException;
import com.unswsoc.backend.exception.LastPresidentException;
import com.unswsoc.backend.exception.MembershipAlreadyRevokedException;
import com.unswsoc.backend.exception.MembershipNotFoundException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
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
import org.springframework.dao.DataIntegrityViolationException;
import jakarta.persistence.EntityManager;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({MembershipReviewService.class, AccessPolicy.class, MembershipHistory.class})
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

	@Autowired
	private MembershipIssuanceJobRepository issuanceJobs;

	@Autowired
	private EntityManager entityManager;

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
	void executiveRevokesAMembershipAndTheRowRecordsWhoWhenAndWhy() {
		Membership membership = member(applicant);

		Membership revoked = reviews.revoke(exec.getId(), society.getId(), membership.getId(), "  Left the club  ");

		assertThat(revoked.getStatus()).isEqualTo(MembershipStatus.REVOKED);
		assertThat(revoked.getRevokedAt()).isEqualTo(NOW);
		assertThat(revoked.getRevokedBy().getId()).isEqualTo(exec.getId());
		assertThat(revoked.getRevocationReason()).isEqualTo("Left the club");
		entityManager.flush();
		entityManager.clear();
		Membership stored = memberships.findById(membership.getId()).orElseThrow();
		assertThat(stored.getStatus()).isEqualTo(MembershipStatus.REVOKED);
		assertThat(stored.statusAt(NOW.plus(Duration.ofDays(1)))).isEqualTo(MembershipStatus.REVOKED);
		assertThat(stored.getRevocationReason()).isEqualTo("Left the club");
	}

	@Test
	void aRevocationWithoutAUsableReasonChangesNothing() {
		Membership membership = member(applicant);

		for (String reason : new String[] {null, "", "   ", "x".repeat(Membership.MAX_REASON_LENGTH + 1)}) {
			assertThatThrownBy(() -> reviews.revoke(exec.getId(), society.getId(), membership.getId(), reason))
					.isInstanceOf(IllegalArgumentException.class);
		}

		assertThat(membership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(membership.getRevokedAt()).isNull();
		assertThat(reviews.revoke(exec.getId(), society.getId(), membership.getId(), "x".repeat(Membership.MAX_REASON_LENGTH))
				.getRevocationReason()).hasSize(Membership.MAX_REASON_LENGTH);
	}

	@Test
	void onlyTheSocietysOwnExecutivesCanRevoke() {
		Membership membership = member(applicant);

		assertThatThrownBy(() -> reviews.revoke(otherExec.getId(), society.getId(), membership.getId(), "Not mine"))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> reviews.revoke(applicant.getId(), society.getId(), membership.getId(), "Self"))
				.isInstanceOf(AccessDeniedException.class);

		assertThat(membership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(membership.getRevokedAt()).isNull();
	}

	@Test
	void aMembershipOfAnotherSocietyIsNotFoundEvenForAnExecutive() {
		Membership elsewhere = memberships.save(new Membership(
				applicant, otherSociety, MembershipStatus.ACTIVE, NOW.minus(Duration.ofDays(10)), END_OF_YEAR));

		assertThatThrownBy(() -> reviews.revoke(exec.getId(), society.getId(), elsewhere.getId(), "Wrong society"))
				.isInstanceOf(MembershipNotFoundException.class);
		assertThatThrownBy(() -> reviews.revoke(exec.getId(), society.getId(), UUID.randomUUID(), "No such member"))
				.isInstanceOf(MembershipNotFoundException.class);

		assertThat(elsewhere.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
	}

	@Test
	void aMembershipWhoseTermHasRunOutCanStillBeRevoked() {
		Membership lapsed = memberships.save(new Membership(
				applicant, society, MembershipStatus.ACTIVE, NOW.minus(Duration.ofDays(400)), NOW.minus(Duration.ofDays(35))));
		assertThat(lapsed.statusAt(NOW)).isEqualTo(MembershipStatus.EXPIRED);

		reviews.revoke(exec.getId(), society.getId(), lapsed.getId(), "Removed for conduct");

		assertThat(lapsed.statusAt(NOW)).isEqualTo(MembershipStatus.REVOKED);
	}

	@Test
	void revokingTwiceIsRefusedAndKeepsTheFirstRecord() {
		Membership membership = member(applicant);
		reviews.revoke(exec.getId(), society.getId(), membership.getId(), "First reason");

		assertThatThrownBy(() -> reviews.revoke(exec.getId(), society.getId(), membership.getId(), "Second reason"))
				.isInstanceOf(MembershipAlreadyRevokedException.class);

		assertThat(membership.getRevocationReason()).isEqualTo("First reason");
	}

	@Test
	void revokingAnExecutivesMembershipEndsTheirManagementAuthorityOverThatSocietyOnly() {
		User otherExec = user("Pat Other");
		Society elsewhere = society("elsewhere", "Elsewhere Society");
		executive(otherExec, society);
		executive(otherExec, elsewhere);
		Membership theirMembership = member(otherExec);

		reviews.revoke(exec.getId(), society.getId(), theirMembership.getId(), "Stepped down");

		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(otherExec.getId(), RoleName.EXECUTIVE, society.getId()))
				.isFalse();
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(otherExec.getId(), RoleName.EXECUTIVE, elsewhere.getId()))
				.isTrue();
		assertThatThrownBy(() -> reviews.members(otherExec.getId(), society.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThatThrownBy(() -> reviews.pendingApplications(otherExec.getId(), society.getId()))
				.isInstanceOf(AccessDeniedException.class);
	}

	@Test
	void aTreasurerCannotRevokeTheLastPresidentAndTheSocietyKeepsThem() {
		User treasurer = user("Terry Treasurer");
		User president = user("Pat President");
		executive(treasurer, society, "Treasurer");
		executive(president, society, "President");
		Membership presidentsMembership = member(president);

		assertThatThrownBy(() -> reviews.revoke(treasurer.getId(), society.getId(), presidentsMembership.getId(), "Coup"))
				.isInstanceOf(LastPresidentException.class)
				.hasMessageContaining("Assign another president");

		assertThat(presidentsMembership.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(presidentsMembership.getRevokedAt()).isNull();
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(president.getId(), RoleName.EXECUTIVE, society.getId()))
				.isTrue();
	}

	@Test
	void aPresidentCanBeRevokedOnceAnotherPresidentExists() {
		User treasurer = user("Terry Treasurer");
		User firstPresident = user("Pat President");
		User secondPresident = user("Sam President");
		executive(treasurer, society, "Treasurer");
		executive(firstPresident, society, "President");
		executive(secondPresident, society, "president");
		Membership firstsMembership = member(firstPresident);

		reviews.revoke(treasurer.getId(), society.getId(), firstsMembership.getId(), "Handed over");

		assertThat(firstsMembership.getStatus()).isEqualTo(MembershipStatus.REVOKED);
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(firstPresident.getId(), RoleName.EXECUTIVE, society.getId()))
				.isFalse();
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(secondPresident.getId(), RoleName.EXECUTIVE, society.getId()))
				.isTrue();
	}

	@Test
	void anotherSocietysPresidentDoesNotCountAsThisSocietysPresident() {
		User treasurer = user("Terry Treasurer");
		User president = user("Pat President");
		executive(treasurer, society, "Treasurer");
		executive(president, society, "President");
		executive(user("Other President"), otherSociety, "President");
		Membership presidentsMembership = member(president);

		assertThatThrownBy(() -> reviews.revoke(treasurer.getId(), society.getId(), presidentsMembership.getId(), "No"))
				.isInstanceOf(ExecutiveRoleConflictException.class);
	}

	@Test
	void anExecutiveWithAnotherTitleCanStillBeRevoked() {
		User treasurer = user("Terry Treasurer");
		executive(treasurer, society, "Treasurer");
		Membership treasurersMembership = member(treasurer);

		reviews.revoke(exec.getId(), society.getId(), treasurersMembership.getId(), "Removed");

		assertThat(treasurersMembership.getStatus()).isEqualTo(MembershipStatus.REVOKED);
	}

	@Test
	void anExecutiveCannotRevokeTheirOwnMembershipAndKeepsTheirRole() {
		Membership own = member(exec);

		assertThatThrownBy(() -> reviews.revoke(exec.getId(), society.getId(), own.getId(), "Self"))
				.isInstanceOf(CannotRevokeOwnMembershipException.class);

		assertThat(own.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(exec.getId(), RoleName.EXECUTIVE, society.getId()))
				.isTrue();
	}

	@Test
	void approvingAgainAfterARevocationStartsAFreshTermAndClearsTheRecord() {
		Membership membership = member(applicant);
		reviews.revoke(exec.getId(), society.getId(), membership.getId(), "Removed");
		MembershipApplication again = apply(applicant, society, NOW.minus(Duration.ofHours(1)));

		Membership renewed = reviews.approve(exec.getId(), society.getId(), again.getId());

		assertThat(renewed.getId()).isEqualTo(membership.getId());
		assertThat(renewed.getStatus()).isEqualTo(MembershipStatus.ACTIVE);
		assertThat(renewed.getRevokedAt()).isNull();
		assertThat(renewed.getRevokedBy()).isNull();
		assertThat(renewed.getRevocationReason()).isNull();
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
	void approvalPersistsIssuanceIntentWithoutAnyIssuerOrWalletBean() {
		MembershipApplication application = apply(applicant, society, NOW.minusSeconds(3600));
		Membership membership = reviews.approve(exec.getId(), society.getId(), application.getId());
		entityManager.flush();
		entityManager.clear();

		MembershipIssuanceJob job = issuanceJobs.findByApplicationId(application.getId()).orElseThrow();
		assertThat(job.getId()).isNotNull();
		assertThat(job.getMembership().getId()).isEqualTo(membership.getId());
		assertThat(job.getStatus()).isEqualTo(MembershipIssuanceJobStatus.WAITING_FOR_HOLDER);
		assertThat(job.getQueuedAt()).isEqualTo(NOW);
		assertThat(job.getValidFrom()).isEqualTo(NOW);
		assertThat(job.getValidUntil()).isEqualTo(END_OF_YEAR);
		assertThat(memberships.findById(membership.getId()).orElseThrow().getStatus()).isEqualTo(MembershipStatus.ACTIVE);
	}

	@Test
	void duplicateApprovalDoesNotCreateAnotherIssuanceOperation() {
		MembershipApplication application = apply(applicant, society, NOW.minusSeconds(3600));
		Membership membership = reviews.approve(exec.getId(), society.getId(), application.getId());
		UUID operationId = issuanceJobs.findByApplicationId(application.getId()).orElseThrow().getId();

		assertThatThrownBy(() -> reviews.approve(exec.getId(), society.getId(), application.getId()))
				.isInstanceOf(ApplicationAlreadyDecidedException.class);
		assertThat(issuanceJobs.findAllByMembershipIdOrderByQueuedAtAsc(membership.getId()))
				.extracting(MembershipIssuanceJob::getId).containsExactly(operationId);
	}

	@Test
	void databasePreventsTwoJobsForTheSameApprovedApplication() {
		MembershipApplication application = apply(applicant, society, NOW.minusSeconds(3600));
		Membership membership = reviews.approve(exec.getId(), society.getId(), application.getId());
		issuanceJobs.flush();

		assertThatThrownBy(() -> issuanceJobs.saveAndFlush(new MembershipIssuanceJob(application, membership, NOW)))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void laterMembershipChangesDoNotRewriteTheQueuedTerm() {
		MembershipApplication application = apply(applicant, society, NOW.minusSeconds(3600));
		Membership membership = reviews.approve(exec.getId(), society.getId(), application.getId());
		membership.renew(NOW.plusSeconds(86400), END_OF_YEAR.plusSeconds(86400));
		entityManager.flush();
		entityManager.clear();

		MembershipIssuanceJob job = issuanceJobs.findByApplicationId(application.getId()).orElseThrow();
		assertThat(job.getValidFrom()).isEqualTo(NOW);
		assertThat(job.getValidUntil()).isEqualTo(END_OF_YEAR);
	}

	@Test
	void unapprovedOrMismatchedMembershipCannotBecomeAnIssuanceJob() {
		MembershipApplication application = apply(applicant, society, NOW.minusSeconds(3600));
		Membership membership = memberships.save(new Membership(applicant, society, MembershipStatus.ACTIVE, NOW, END_OF_YEAR));
		assertThatThrownBy(() -> new MembershipIssuanceJob(application, membership, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		application.approve(exec, NOW);
		Membership unrelated = memberships.save(new Membership(user("Other Member"), society,
				MembershipStatus.ACTIVE, NOW, END_OF_YEAR));
		assertThatThrownBy(() -> new MembershipIssuanceJob(application, unrelated, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		Membership expired = new Membership(applicant, society, MembershipStatus.EXPIRED, NOW, END_OF_YEAR);
		assertThatThrownBy(() -> new MembershipIssuanceJob(application, expired, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		Membership elsewhere = new Membership(applicant, otherSociety, MembershipStatus.ACTIVE, NOW, END_OF_YEAR);
		assertThatThrownBy(() -> new MembershipIssuanceJob(application, elsewhere, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new MembershipIssuanceJob(application, membership, END_OF_YEAR))
				.isInstanceOf(IllegalArgumentException.class);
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
		assertThat(issuanceJobs.findByApplicationId(application.getId()).orElseThrow().getMembership().getId())
				.isEqualTo(lapsed.getId());
	}

	@Test
	void renewalQueuesANewOperationAndPreservesThePreviousTerm() {
		Instant previousStart = NOW.minus(Duration.ofDays(400));
		Instant previousEnd = NOW.minus(Duration.ofDays(35));
		Membership membership = memberships.save(new Membership(applicant, society,
				MembershipStatus.ACTIVE, previousStart, previousEnd));
		MembershipApplication previous = applications.save(new MembershipApplication(applicant, society,
				ApplicationStatus.APPROVED, previousStart.minusSeconds(3600), previousStart, exec));
		MembershipIssuanceJob previousJob = issuanceJobs.save(new MembershipIssuanceJob(previous, membership, previousStart));
		MembershipApplication current = apply(applicant, society, NOW.minusSeconds(3600));

		reviews.approve(exec.getId(), society.getId(), current.getId());
		entityManager.flush();
		entityManager.clear();

		assertThat(issuanceJobs.findAllByMembershipIdOrderByQueuedAtAsc(membership.getId())).hasSize(2);
		MembershipIssuanceJob oldJob = issuanceJobs.findById(previousJob.getId()).orElseThrow();
		assertThat(oldJob.getValidFrom()).isEqualTo(previousStart);
		assertThat(oldJob.getValidUntil()).isEqualTo(previousEnd);
		MembershipIssuanceJob newJob = issuanceJobs.findByApplicationId(current.getId()).orElseThrow();
		assertThat(newJob.getId()).isNotEqualTo(oldJob.getId());
		assertThat(newJob.getValidFrom()).isEqualTo(NOW);
		assertThat(newJob.getValidUntil()).isEqualTo(END_OF_YEAR);
	}

	@Test
	void rejectingRecordsTheReviewWithoutCreatingAMembership() {
		MembershipApplication application = apply(applicant, society, NOW.minus(Duration.ofDays(1)));

		reviews.reject(exec.getId(), society.getId(), application.getId());
		applications.flush();

		assertThat(application.getStatus()).isEqualTo(ApplicationStatus.REJECTED);
		assertThat(application.getReviewedBy().getId()).isEqualTo(exec.getId());
		assertThat(memberships.findByUserIdAndSocietyId(applicant.getId(), society.getId())).isEmpty();
		assertThat(issuanceJobs.findByApplicationId(application.getId())).isEmpty();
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
		assertThat(issuanceJobs.findByApplicationId(application.getId())).isEmpty();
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

	private Membership member(User who) {
		return memberships.save(new Membership(who, society, MembershipStatus.ACTIVE, NOW.minus(Duration.ofDays(10)), END_OF_YEAR));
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

	private void executive(User user, Society of, String title) {
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		roleAssignments.save(new RoleAssignment(user, role, of, title));
	}

	private MembershipApplication apply(User who, Society to, Instant appliedAt) {
		return applications.save(new MembershipApplication(who, to, ApplicationStatus.PENDING, appliedAt, null, null));
	}
}
