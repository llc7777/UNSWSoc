package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.SocietyAlreadyReviewedException;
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

/** Two admins deciding the same society request at once (review #9): real transactions, nothing rolled back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({SocietyService.class, MembershipHistory.class})
class SocietyReviewConcurrencyTests {

	@TestConfiguration
	static class SystemClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.systemUTC();
		}
	}

	@Autowired
	private SocietyService service;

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
	private MembershipIssuanceJobRepository jobs;

	private Society society;
	private User firstAdmin;
	private User secondAdmin;
	private User requester;

	@BeforeEach
	void pendingRequest() {
		Role admin = roles.findById(RoleName.ADMIN).orElseGet(() -> roles.save(new Role(RoleName.ADMIN)));
		roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		firstAdmin = users.save(new User("First Admin", "first.admin@race.test", UserStatus.ACTIVE));
		secondAdmin = users.save(new User("Second Admin", "second.admin@race.test", UserStatus.ACTIVE));
		requester = users.save(new User("Race Requester", "requester@race.test", UserStatus.ACTIVE));
		roleAssignments.save(new RoleAssignment(firstAdmin, admin, null));
		roleAssignments.save(new RoleAssignment(secondAdmin, admin, null));
		society = societies.save(new Society("race-rowing", "Race Rowing Club", "About", requester));
	}

	@AfterEach
	void cleanUp() {
		jobs.findBySocietyApprovalId(society.getId()).ifPresent(jobs::delete);
		memberships.deleteAll(memberships.findAllBySocietyId(society.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(requester.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(firstAdmin.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(secondAdmin.getId()));
		societies.delete(society);
		users.deleteAll(List.of(firstAdmin, secondAdmin, requester));
	}

	@Test
	void secondAdminWaitsForTheFirstAndThenSeesItDecided() throws Exception {
		CountDownLatch approvedButNotCommitted = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		CompletableFuture<Void> first = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(status -> {
			service.approve(firstAdmin.getId(), society.getId());
			approvedButNotCommitted.countDown();
			pause(Duration.ofMillis(500));
		}));
		assertThat(approvedButNotCommitted.await(10, TimeUnit.SECONDS)).isTrue();

		assertThatThrownBy(() -> service.reject(secondAdmin.getId(), society.getId(), "Duplicate"))
				.isInstanceOf(SocietyAlreadyReviewedException.class);
		first.get(10, TimeUnit.SECONDS);

		assertThat(societies.findById(society.getId()).orElseThrow().getStatus()).isEqualTo(SocietyStatus.APPROVED);
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(requester.getId(), RoleName.EXECUTIVE,
				society.getId())).isTrue();
		assertThat(jobs.findBySocietyApprovalId(society.getId())).isPresent();
	}

	@Test
	void concurrentApprovalsCreateOnlyOneFounderJob() throws Exception {
		CountDownLatch approvedButNotCommitted = new CountDownLatch(1);
		TransactionTemplate transaction = new TransactionTemplate(transactionManager);
		CompletableFuture<Void> first = CompletableFuture.runAsync(() -> transaction.executeWithoutResult(status -> {
			service.approve(firstAdmin.getId(), society.getId());
			approvedButNotCommitted.countDown();
			pause(Duration.ofMillis(500));
		}));
		assertThat(approvedButNotCommitted.await(10, TimeUnit.SECONDS)).isTrue();
		assertThatThrownBy(() -> service.approve(secondAdmin.getId(), society.getId()))
				.isInstanceOf(SocietyAlreadyReviewedException.class);
		first.get(10, TimeUnit.SECONDS);
		var job = jobs.findBySocietyApprovalId(society.getId()).orElseThrow();
		assertThat(jobs.findAllByMembershipIdOrderByQueuedAtAsc(job.getMembership().getId())).hasSize(1);
	}

	@Test
	void rollbackRemovesApprovalMembershipRoleAndJobTogether() {
		new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
			service.approve(firstAdmin.getId(), society.getId());
			assertThat(jobs.findBySocietyApprovalId(society.getId())).isPresent();
			status.setRollbackOnly();
		});
		assertThat(societies.findById(society.getId()).orElseThrow().getStatus()).isEqualTo(SocietyStatus.PENDING);
		assertThat(jobs.findBySocietyApprovalId(society.getId())).isEmpty();
		assertThat(memberships.findByUserIdAndSocietyId(requester.getId(), society.getId())).isEmpty();
		assertThat(roleAssignments.existsByUserIdAndRoleNameAndSocietyId(requester.getId(), RoleName.EXECUTIVE,
				society.getId())).isFalse();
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
