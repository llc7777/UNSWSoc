package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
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
import com.unswsoc.backend.exception.SocietyAlreadyReviewedException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({SocietyService.class, MembershipIssuanceEligibilityService.class})
class FounderMembershipIssuanceTests {

	private static final Instant NOW = Instant.parse("2026-10-29T08:00:00Z");

	@TestConfiguration
	static class FixedClock {
		@Bean
		Clock clock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}
	}

	@Autowired private SocietyService service;
	@Autowired private MembershipIssuanceEligibilityService eligibility;
	@Autowired private MembershipIssuanceJobRepository jobs;
	@Autowired private MembershipApplicationRepository applications;
	@Autowired private MembershipRepository memberships;
	@Autowired private SocietyRepository societies;
	@Autowired private UserRepository users;
	@Autowired private RoleRepository roles;
	@Autowired private RoleAssignmentRepository assignments;
	@Autowired private EntityManager entityManager;
	@Autowired private JdbcTemplate jdbc;

	private User founder;
	private User admin;
	private Society society;

	@BeforeEach
	void pendingSociety() {
		founder = user("Founder");
		admin = user("Admin");
		Role adminRole = roles.findById(RoleName.ADMIN).orElseGet(() -> roles.save(new Role(RoleName.ADMIN)));
		roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(admin, adminRole, null));
		society = societies.save(new Society("founder-" + UUID.randomUUID(), "Founder Club", "About", founder));
	}

	@Test
	void approvalQueuesOneEligibleFounderJobWithoutFabricatingAnApplication() {
		long applicationCount = applications.count();
		MembershipIssuanceJob job = approve();
		entityManager.clear();
		MembershipIssuanceJob saved = jobs.findById(job.getId()).orElseThrow();

		assertThat(saved.getApplication()).isNull();
		assertThat(saved.getSocietyApproval().getId()).isEqualTo(society.getId());
		assertThat(saved.getMembership().getUser().getId()).isEqualTo(founder.getId());
		assertThat(saved.getStatus()).isEqualTo(MembershipIssuanceJobStatus.WAITING_FOR_HOLDER);
		assertThat(saved.getValidFrom()).isEqualTo(NOW);
		assertThat(saved.getValidUntil()).isEqualTo(MembershipReviewService.endOfYear(NOW));
		assertThat(applications.count()).isEqualTo(applicationCount);
		assertThat(eligibility.check(saved.getId())).isEqualTo(MembershipIssuanceEligibility.ELIGIBLE);
		assertThat(assignments.findAllByUserId(founder.getId())).anySatisfy(assignment ->
				assertThat(assignment.getTitle()).isEqualTo(ExecutiveService.PRESIDENT));
	}

	@Test
	void retryDoesNotCreateAnotherJobOrRenewTheMembership() {
		MembershipIssuanceJob first = approve();
		assertThatThrownBy(() -> service.approve(admin.getId(), society.getId()))
				.isInstanceOf(SocietyAlreadyReviewedException.class);
		assertThat(jobs.findAllByMembershipIdOrderByQueuedAtAsc(first.getMembership().getId()))
				.extracting(MembershipIssuanceJob::getId).containsExactly(first.getId());
	}

	@Test
	void societyWithoutARequesterGetsNoFounderJob() {
		Society legacy = societies.save(new Society("legacy-" + UUID.randomUUID(), "Legacy Club", "About", SocietyStatus.PENDING));
		service.approve(admin.getId(), legacy.getId());
		entityManager.flush();
		assertThat(jobs.findBySocietyApprovalId(legacy.getId())).isEmpty();
	}

	@Test
	void suspendedSocietyApprovalIsRefusedEvenIfTheManagedEntityIsStale() {
		MembershipIssuanceJob job = approve();
		jdbc.update("update societies set status = 'SUSPENDED' where id = ?", society.getId());
		assertThat(society.getStatus()).isEqualTo(SocietyStatus.APPROVED);
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.SOURCE_NOT_APPROVED);
	}

	@Test
	void removingTheAdminApprovalRefusesTheJob() {
		MembershipIssuanceJob job = approve();
		jdbc.update("update societies set reviewed_by_id = null where id = ?", society.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.SOURCE_NOT_APPROVED);
	}

	@Test
	void anotherRequesterCannotInheritTheFounderJob() {
		MembershipIssuanceJob job = approve();
		jdbc.update("update societies set requested_by_id = ? where id = ?", admin.getId(), society.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_MISMATCH);
	}

	@Test
	void factoryRejectsAnUnapprovedSocietyOrAnotherMembersMembership() {
		Membership membership = memberships.save(new Membership(founder, society, MembershipStatus.ACTIVE,
				NOW, NOW.plusSeconds(3600)));
		assertThatThrownBy(() -> MembershipIssuanceJob.forSocietyApproval(society, membership, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		society.approve(admin);
		Membership other = new Membership(admin, society, MembershipStatus.ACTIVE, NOW, NOW.plusSeconds(3600));
		assertThatThrownBy(() -> MembershipIssuanceJob.forSocietyApproval(society, other, NOW))
				.isInstanceOf(IllegalArgumentException.class);
	}

	private MembershipIssuanceJob approve() {
		service.approve(admin.getId(), society.getId());
		entityManager.flush();
		return jobs.findBySocietyApprovalId(society.getId()).orElseThrow();
	}

	private User user(String name) {
		return users.save(new User(name, UUID.randomUUID() + "@founder.test", UserStatus.ACTIVE));
	}
}
