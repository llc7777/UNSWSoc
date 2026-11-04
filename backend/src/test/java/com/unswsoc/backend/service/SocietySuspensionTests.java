package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.dto.UpdateVoteRequest;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.dto.SocietySummaryResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.exception.SocietyStatusConflictException;
import com.unswsoc.backend.exception.SocietySuspendedException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class SocietySuspensionTests {

	private static final Instant NOW = Instant.now();

	@Autowired
	private SocietySuspensionService service;

	@Autowired
	private SocietyDirectoryService directory;

	@Autowired
	private MembershipReviewService reviews;

	@Autowired
	private VoteService votes;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository assignments;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private JdbcTemplate jdbc;

	private Society society;
	private User admin;
	private User executive;
	private Membership membership;

	@BeforeEach
	void approvedSocietyWithAnExecutiveAndAMember() {
		society = societies.save(new Society("suspend-rowing", "Suspend Rowing Club", "We row", SocietyStatus.APPROVED));
		admin = users.save(new User("Suspend Admin", "suspend.admin@example.test", UserStatus.ACTIVE));
		executive = users.save(new User("Suspend Exec", "suspend.exec@example.test", UserStatus.ACTIVE));
		User member = users.save(new User("Suspend Member", "suspend.member@example.test", UserStatus.ACTIVE));
		assignments.save(new RoleAssignment(admin, role(RoleName.ADMIN), null));
		assignments.save(new RoleAssignment(executive, role(RoleName.EXECUTIVE), society, "President"));
		membership = memberships.save(new Membership(member, society, MembershipStatus.ACTIVE,
				NOW.minus(10, ChronoUnit.DAYS), NOW.plus(100, ChronoUnit.DAYS)));
	}

	private Role role(RoleName name) {
		return roles.findById(name).orElseGet(() -> roles.save(new Role(name)));
	}

	private boolean listedInDirectory() {
		return directory.browse("Suspend Rowing", null, 0, 50).content().stream()
				.map(SocietySummaryResponse::id)
				.anyMatch(society.getId()::equals);
	}

	private ExecutiveSocietyResponse asSeenByItsExecutive() {
		return reviews.executiveSocieties(executive.getId()).stream()
				.filter(found -> found.societyId().equals(society.getId()))
				.findFirst()
				.orElseThrow();
	}

	@Test
	void suspendedSocietyLeavesTheDirectoryButKeepsItsMemberships() {
		assertTrue(listedInDirectory());

		Society suspended = service.suspend(admin.getId(), society.getId(), "  Breach of the code of conduct  ");

		assertEquals(SocietyStatus.SUSPENDED, suspended.getStatus());
		assertEquals("Breach of the code of conduct", suspended.getSuspensionReason());
		assertFalse(listedInDirectory());
		assertThrows(SocietyNotFoundException.class, () -> directory.get(society.getId()));
		assertEquals(MembershipStatus.ACTIVE, memberships.findById(membership.getId()).orElseThrow().getStatus());
	}

	@Test
	void executivesSeeWhyTheirSocietyWasSuspended() {
		service.suspend(admin.getId(), society.getId(), "Breach of the code of conduct");

		ExecutiveSocietyResponse seen = asSeenByItsExecutive();

		assertEquals(SocietyStatus.SUSPENDED, seen.status());
		assertEquals("Breach of the code of conduct", seen.suspensionReason());
	}

	@Test
	void reactivatingRestoresTheSocietyAndClearsTheReason() {
		service.suspend(admin.getId(), society.getId(), "Breach of the code of conduct");

		Society reactivated = service.reactivate(admin.getId(), society.getId());

		assertEquals(SocietyStatus.APPROVED, reactivated.getStatus());
		assertNull(reactivated.getSuspensionReason());
		assertNull(reactivated.getSuspendedAt());
		assertTrue(listedInDirectory());
		assertEquals(SocietyStatus.APPROVED, asSeenByItsExecutive().status());
	}

	@Test
	void adminsManageApprovedAndSuspendedSocietiesButNotRequests() {
		Society suspended = societies.save(new Society("suspend-archery", "Suspend Archery", "We shoot",
				SocietyStatus.APPROVED));
		service.suspend(admin.getId(), suspended.getId(), "Breach");
		Society pending = societies.save(new Society("suspend-pending", "Suspend Pending", "Waiting", executive));

		List<UUID> listed = service.manageable(admin.getId()).stream().map(Society::getId).toList();

		assertTrue(listed.contains(suspended.getId()));
		assertTrue(listed.indexOf(suspended.getId()) < listed.indexOf(society.getId()));
		assertFalse(listed.contains(pending.getId()));
		assertThrows(AccessDeniedException.class, () -> service.manageable(executive.getId()));
	}

	@Test
	void executivesCannotCreateOrEditVotesWhileSuspended() {
		VoteResponse agm = votes.create(executive.getId(), society.getId(), agm());
		service.suspend(admin.getId(), society.getId(), "Breach");

		assertThrows(SocietySuspendedException.class, () -> votes.create(executive.getId(), society.getId(), agm()));
		assertThrows(SocietySuspendedException.class, () -> votes.update(executive.getId(), society.getId(),
				agm.voteId(), new UpdateVoteRequest("Edited", "", agm.opensAt(), agm.closesAt(),
						agm.eligibilityCutoff(), List.of("Yes", "No"))));

		service.reactivate(admin.getId(), society.getId());
		assertEquals("AGM", votes.create(executive.getId(), society.getId(), agm()).title());
	}

	private static CreateVoteRequest agm() {
		Instant opens = Instant.now().plus(1, ChronoUnit.DAYS);
		return new CreateVoteRequest("AGM", "", opens, opens.plus(1, ChronoUnit.DAYS), opens, List.of("Yes", "No"));
	}

	@Test
	void onlyAdminsCanSuspendOrReactivate() {
		assertThrows(AccessDeniedException.class,
				() -> service.suspend(executive.getId(), society.getId(), "Breach"));
		assertThrows(AccessDeniedException.class, () -> service.reactivate(executive.getId(), society.getId()));
		assertEquals(SocietyStatus.APPROVED, societies.findById(society.getId()).orElseThrow().getStatus());
	}

	@Test
	void onlyAnApprovedSocietyCanBeSuspended() {
		Society pending = societies.save(new Society("suspend-pending", "Suspend Pending", "Waiting", executive));

		assertThrows(SocietyStatusConflictException.class,
				() -> service.suspend(admin.getId(), pending.getId(), "Breach"));
		service.suspend(admin.getId(), society.getId(), "Breach");
		assertThrows(SocietyStatusConflictException.class,
				() -> service.suspend(admin.getId(), society.getId(), "Again"));
	}

	@Test
	void onlyASuspendedSocietyCanBeReactivated() {
		assertThrows(SocietyStatusConflictException.class, () -> service.reactivate(admin.getId(), society.getId()));
	}

	@Test
	void unknownSocietyIsNotFound() {
		assertThrows(SocietyNotFoundException.class,
				() -> service.suspend(admin.getId(), UUID.randomUUID(), "Breach"));
	}

	// One refused statement per test: PostgreSQL aborts the rest of the transaction after the first failure
	@Test
	void databaseRefusesAReasonOnASocietyThatIsNotSuspended() {
		societies.flush();

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"UPDATE societies SET suspension_reason = 'Stale', suspended_at = now() WHERE id = ?", society.getId()));
	}

	@Test
	void databaseRefusesAReasonWithoutWhenItHappened() {
		societies.flush();

		assertThrows(DataIntegrityViolationException.class, () -> jdbc.update(
				"UPDATE societies SET status = 'SUSPENDED', suspension_reason = 'No time' WHERE id = ?", society.getId()));
	}
}
