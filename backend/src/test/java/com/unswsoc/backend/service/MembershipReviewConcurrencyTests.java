package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.ApplicationAlreadyDecidedException;
import com.unswsoc.backend.exception.MembershipAlreadyRevokedException;
import org.springframework.security.access.AccessDeniedException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Two executives deciding the same application at once: real transactions, nothing rolled back for us. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({MembershipReviewService.class, AccessPolicy.class, MembershipHistory.class})
class MembershipReviewConcurrencyTests {

	@TestConfiguration
	static class SystemClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.systemUTC();
		}
	}

	@Autowired
	private MembershipReviewService reviews;

	@Autowired
	private PlatformTransactionManager transactionManager;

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

	private Society society;
	private User firstExec;
	private User secondExec;
	private User applicant;
	private MembershipApplication application;

	@BeforeEach
	void pendingApplication() {
		society = societies.save(new Society("race-hiking", "Race Hiking Club", "About", SocietyStatus.APPROVED));
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		firstExec = users.save(new User("First Exec", "first.exec@race.test", UserStatus.ACTIVE));
		secondExec = users.save(new User("Second Exec", "second.exec@race.test", UserStatus.ACTIVE));
		roleAssignments.save(new RoleAssignment(firstExec, role, society));
		roleAssignments.save(new RoleAssignment(secondExec, role, society));
		applicant = users.save(new User("Race Applicant", "applicant@race.test", UserStatus.ACTIVE));
		application = applications.save(new MembershipApplication(applicant, society, ApplicationStatus.PENDING,
				Instant.now().minus(Duration.ofDays(1)), null, null));
	}

	@AfterEach
	void cleanUp() {
		memberships.findAllBySocietyId(society.getId()).forEach(membership ->
				issuanceJobs.deleteAll(issuanceJobs.findAllByMembershipIdOrderByQueuedAtAsc(membership.getId())));
		memberships.deleteAll(memberships.findAllBySocietyId(society.getId()));
		applications.deleteAll(applications.findAllBySocietyId(society.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(firstExec.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(secondExec.getId()));
		societies.delete(society);
		users.deleteAll(List.of(firstExec, secondExec, applicant));
	}

	@Test
	void secondExecutiveWaitsForTheFirstAndThenSeesItDecided() throws Exception {
		CountDownLatch approvedButNotCommitted = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		CompletableFuture<Void> first = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(status -> {
			reviews.approve(firstExec.getId(), society.getId(), application.getId());
			approvedButNotCommitted.countDown();
			pause(Duration.ofMillis(500));
		}));
		assertThat(approvedButNotCommitted.await(10, TimeUnit.SECONDS)).isTrue();

		assertThatThrownBy(() -> reviews.reject(secondExec.getId(), society.getId(), application.getId()))
				.isInstanceOf(ApplicationAlreadyDecidedException.class);
		first.get(10, TimeUnit.SECONDS);

		MembershipApplication saved = applications.findById(application.getId()).orElseThrow();
		assertThat(saved.getStatus()).isEqualTo(ApplicationStatus.APPROVED);
		assertThat(memberships.findByUserIdAndSocietyId(applicant.getId(), society.getId())).isPresent();
		assertThat(issuanceJobs.findByApplicationId(application.getId())).isPresent();
	}

	@Test
	void secondExecutiveRevokingTheSameMemberWaitsAndThenSeesItRevoked() throws Exception {
		Membership membership = memberships.save(new Membership(applicant, society, MembershipStatus.ACTIVE,
				Instant.now().minus(Duration.ofDays(1)), Instant.now().plus(Duration.ofDays(30))));
		CountDownLatch revokedButNotCommitted = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		CompletableFuture<Void> first = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(status -> {
			reviews.revoke(firstExec.getId(), society.getId(), membership.getId(), "First reason");
			revokedButNotCommitted.countDown();
			pause(Duration.ofMillis(500));
		}));
		assertThat(revokedButNotCommitted.await(10, TimeUnit.SECONDS)).isTrue();

		assertThatThrownBy(() -> reviews.revoke(secondExec.getId(), society.getId(), membership.getId(), "Second reason"))
				.isInstanceOf(MembershipAlreadyRevokedException.class);
		first.get(10, TimeUnit.SECONDS);

		Membership saved = memberships.findById(membership.getId()).orElseThrow();
		assertThat(saved.getStatus()).isEqualTo(MembershipStatus.REVOKED);
		assertThat(saved.getRevocationReason()).isEqualTo("First reason");
		assertThat(saved.getRevokedBy().getId()).isEqualTo(firstExec.getId());
	}

	@Test
	void twoPresidentsRevokingEachOtherAtOnceLeaveTheSocietyWithOnePresident() throws Exception {
		// Different membership rows, so only the society lock stops both from going through
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(firstExec.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(secondExec.getId()));
		Role role = roles.findById(RoleName.EXECUTIVE).orElseThrow();
		roleAssignments.save(new RoleAssignment(firstExec, role, society, "President"));
		roleAssignments.save(new RoleAssignment(secondExec, role, society, "President"));
		Membership firstMembership = memberships.save(new Membership(firstExec, society, MembershipStatus.ACTIVE,
				Instant.now().minus(Duration.ofDays(1)), Instant.now().plus(Duration.ofDays(30))));
		Membership secondMembership = memberships.save(new Membership(secondExec, society, MembershipStatus.ACTIVE,
				Instant.now().minus(Duration.ofDays(1)), Instant.now().plus(Duration.ofDays(30))));
		CountDownLatch revokedButNotCommitted = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		CompletableFuture<Void> first = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(status -> {
			reviews.revoke(firstExec.getId(), society.getId(), secondMembership.getId(), "First revokes second");
			revokedButNotCommitted.countDown();
			pause(Duration.ofMillis(500));
		}));
		assertThat(revokedButNotCommitted.await(10, TimeUnit.SECONDS)).isTrue();

		// The second president waits for the society lock, then finds their own role already gone
		assertThatThrownBy(() -> reviews.revoke(secondExec.getId(), society.getId(), firstMembership.getId(),
				"Second revokes first")).isInstanceOf(AccessDeniedException.class);
		first.get(10, TimeUnit.SECONDS);

		assertThat(memberships.findById(secondMembership.getId()).orElseThrow().getStatus())
				.isEqualTo(MembershipStatus.REVOKED);
		assertThat(memberships.findById(firstMembership.getId()).orElseThrow().getStatus())
				.isEqualTo(MembershipStatus.ACTIVE);
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(firstExec.getId(), RoleName.EXECUTIVE,
				society.getId())).isTrue();
	}

	@Test
	void rollbackRemovesBothApprovalAndIssuanceIntent() {
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		transaction.executeWithoutResult(status -> {
			reviews.approve(firstExec.getId(), society.getId(), application.getId());
			issuanceJobs.flush();
			assertThat(issuanceJobs.findByApplicationId(application.getId())).isPresent();
			status.setRollbackOnly();
		});

		assertThat(applications.findById(application.getId()).orElseThrow().getStatus()).isEqualTo(ApplicationStatus.PENDING);
		assertThat(memberships.findByUserIdAndSocietyId(applicant.getId(), society.getId())).isEmpty();
		assertThat(issuanceJobs.findByApplicationId(application.getId())).isEmpty();
	}

	private static void pause(Duration duration) {
		try {
			Thread.sleep(duration);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}
}
