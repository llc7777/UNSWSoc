package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;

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
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;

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
	void rejectionCreatesNeitherMembershipNorJob() {
		service.reject(admin.getId(), society.getId(), "Duplicate society");
		entityManager.flush();
		assertThat(jobs.findBySocietyApprovalId(society.getId())).isEmpty();
		assertThat(memberships.findByUserIdAndSocietyId(founder.getId(), society.getId())).isEmpty();
	}

	@Test
	void nonAdminCannotCreateAForgedFounderJobThroughApproval() {
		assertThatThrownBy(() -> service.approve(founder.getId(), society.getId()))
				.isInstanceOf(AccessDeniedException.class);
		assertThat(jobs.findBySocietyApprovalId(society.getId())).isEmpty();
	}

	@Test
	void societyWithoutARequesterGetsNoFounderJob() {
		Society legacy = societies.save(new Society("legacy-" + UUID.randomUUID(), "Legacy Club", "About", SocietyStatus.PENDING));
		service.approve(admin.getId(), legacy.getId());
		entityManager.flush();
		assertThat(jobs.findBySocietyApprovalId(legacy.getId())).isEmpty();
	}

	@ParameterizedTest
	@EnumSource(value = SocietyStatus.class, names = {"PENDING", "REJECTED", "SUSPENDED"})
	void societyApprovalMustRemainValidEvenIfTheManagedEntityIsStale(SocietyStatus status) {
		MembershipIssuanceJob job = approve();
		jdbc.update("update societies set status = ? where id = ?", status.name(), society.getId());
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
	void suspendedFounderCannotReceiveACredential() {
		MembershipIssuanceJob job = approve();
		jdbc.update("update users set status = 'SUSPENDED' where id = ?", founder.getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.ACCOUNT_NOT_ACTIVE);
	}

	@ParameterizedTest
	@EnumSource(value = MembershipStatus.class, names = {"REVOKED", "EXPIRED"})
	void inactiveFounderMembershipCannotReceiveACredential(MembershipStatus status) {
		MembershipIssuanceJob job = approve();
		jdbc.update("update memberships set status = ? where id = ?", status.name(), job.getMembership().getId());
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_NOT_ACTIVE);
	}

	@Test
	void renewedTermDoesNotReuseTheFounderApprovalJob() {
		MembershipIssuanceJob job = approve();
		job.getMembership().renew(NOW.plusSeconds(60), NOW.plusSeconds(3600));
		entityManager.flush();
		assertThat(eligibility.check(job.getId())).isEqualTo(MembershipIssuanceEligibility.MEMBERSHIP_TERM_CHANGED);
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

	@Test
	void databaseRejectsADuplicateFounderApprovalJob() {
		MembershipIssuanceJob job = approve();
		assertThatThrownBy(() -> jobs.saveAndFlush(MembershipIssuanceJob.forSocietyApproval(society, job.getMembership(), NOW)))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void databaseRequiresAnApprovalSource() {
		MembershipIssuanceJob job = approve();
		assertThatThrownBy(() -> jdbc.update("update membership_issuance_jobs set society_approval_id = null where id = ?", job.getId()))
				.isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void databaseRejectsTwoApprovalSourcesOnOneJob() {
		MembershipIssuanceJob job = approve();
		MembershipApplication application = applications.saveAndFlush(new MembershipApplication(founder, society,
				ApplicationStatus.APPROVED, NOW, NOW, admin));
		assertThatThrownBy(() -> jdbc.update("update membership_issuance_jobs set application_id = ? where id = ?",
				application.getId(), job.getId())).isInstanceOf(DataIntegrityViolationException.class);
	}

	@Test
	void factoryRequiresAnActualReviewerAndAnActiveMembership() {
		Society unreviewed = societies.save(new Society("unreviewed-" + UUID.randomUUID(), "Unreviewed Club", "About", SocietyStatus.APPROVED));
		Membership membership = new Membership(founder, unreviewed, MembershipStatus.ACTIVE, NOW, NOW.plusSeconds(3600));
		assertThatThrownBy(() -> MembershipIssuanceJob.forSocietyApproval(unreviewed, membership, NOW))
				.isInstanceOf(IllegalArgumentException.class);
		society.approve(admin);
		Membership revoked = new Membership(founder, society, MembershipStatus.REVOKED, NOW, NOW.plusSeconds(3600));
		assertThatThrownBy(() -> MembershipIssuanceJob.forSocietyApproval(society, revoked, NOW))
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
