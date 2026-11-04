package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.AssignExecutiveRequest;
import com.unswsoc.backend.dto.SocietyExecutiveResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.ExecutiveNotFoundException;
import com.unswsoc.backend.exception.ExecutiveRoleConflictException;
import com.unswsoc.backend.exception.MembershipNotFoundException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.NotSocietyPresidentException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class ExecutiveServiceTests {

	private static final Instant NOW = Instant.now();

	@Autowired
	private ExecutiveService service;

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

	private Society robotics;
	private User president;
	private User member;
	private Membership membership;
	private RoleAssignment presidentRole;

	@BeforeEach
	void createSocietyWithPresident() {
		robotics = societies.save(new Society("robotics", "Robotics Club", "We build robots", SocietyStatus.APPROVED));
		president = user("President Pat", "pat");
		member = user("Member Max", "max");
		presidentRole = assignments.save(new RoleAssignment(president, executiveRole(), robotics, "President"));
		membership = member(member, MembershipStatus.ACTIVE);
	}

	private User user(String name, String handle) {
		return users.save(new User(name, handle + ".exec@example.test", UserStatus.ACTIVE));
	}

	private Role executiveRole() {
		return roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
	}

	private Membership member(User user, MembershipStatus status) {
		return memberships.save(new Membership(user, robotics, status, NOW.minus(10, ChronoUnit.DAYS),
				NOW.plus(100, ChronoUnit.DAYS)));
	}

	private boolean isExecutive(User user) {
		return assignments.existsByUserIdAndRoleNameAndSocietyId(user.getId(), RoleName.EXECUTIVE, robotics.getId());
	}

	@Test
	void presidentMakesActiveMemberAnExecutive() {
		SocietyExecutiveResponse treasurer = service.assign(president.getId(), robotics.getId(),
				new AssignExecutiveRequest(membership.getId(), " Treasurer "));

		assertEquals("Treasurer", treasurer.title());
		assertTrue(isExecutive(member));
	}

	@Test
	void otherExecutivesCannotAssignRoles() {
		assignments.save(new RoleAssignment(member, executiveRole(), robotics, "Secretary"));
		User other = user("Other Olly", "olly");
		Membership otherMembership = member(other, MembershipStatus.ACTIVE);

		assertThrows(NotSocietyPresidentException.class, () -> service.assign(member.getId(), robotics.getId(),
				new AssignExecutiveRequest(otherMembership.getId(), "Treasurer")));
	}

	@Test
	void onlyActiveMembersCanBecomeExecutives() {
		User revoked = user("Revoked Rae", "rae");
		Membership revokedMembership = member(revoked, MembershipStatus.REVOKED);

		assertThrows(ExecutiveRoleConflictException.class, () -> service.assign(president.getId(),
				robotics.getId(), new AssignExecutiveRequest(revokedMembership.getId(), "Treasurer")));
		assertFalse(isExecutive(revoked));
	}

	@Test
	void membershipFromAnotherSocietyIsNotFound() {
		Society chess = societies.save(new Society("chess", "Chess Club", "We play chess", SocietyStatus.APPROVED));
		Membership chessMembership = memberships.save(new Membership(member, chess, MembershipStatus.ACTIVE,
				NOW, NOW.plus(100, ChronoUnit.DAYS)));

		assertThrows(MembershipNotFoundException.class, () -> service.assign(president.getId(), robotics.getId(),
				new AssignExecutiveRequest(chessMembership.getId(), "Treasurer")));
	}

	@Test
	void memberCannotHoldTwoExecutiveRoles() {
		service.assign(president.getId(), robotics.getId(), new AssignExecutiveRequest(membership.getId(), "Treasurer"));

		assertThrows(ExecutiveRoleConflictException.class, () -> service.assign(president.getId(),
				robotics.getId(), new AssignExecutiveRequest(membership.getId(), "Secretary")));
	}

	@Test
	void removedExecutiveLosesTheRole() {
		SocietyExecutiveResponse treasurer = service.assign(president.getId(), robotics.getId(),
				new AssignExecutiveRequest(membership.getId(), "Treasurer"));

		service.remove(president.getId(), robotics.getId(), treasurer.assignmentId());

		assertFalse(isExecutive(member));
	}

	@Test
	void lastPresidentCannotBeRemoved() {
		assertThrows(ExecutiveRoleConflictException.class,
				() -> service.remove(president.getId(), robotics.getId(), presidentRole.getId()));
		assertTrue(isExecutive(president));
	}

	@Test
	void presidentCanHandOverOnceANewPresidentIsAssigned() {
		SocietyExecutiveResponse next = service.assign(president.getId(), robotics.getId(),
				new AssignExecutiveRequest(membership.getId(), "president"));

		service.remove(member.getId(), robotics.getId(), presidentRole.getId());

		assertFalse(isExecutive(president));
		assertEquals(List.of(next.assignmentId()), service.list(member.getId(), robotics.getId()).stream()
				.map(SocietyExecutiveResponse::assignmentId).toList());
	}

	@Test
	void onlyExecutivesSeeTheExecutiveList() {
		assertEquals(1, service.list(president.getId(), robotics.getId()).size());
		assertThrows(NotSocietyExecutiveException.class, () -> service.list(member.getId(), robotics.getId()));
	}

	@Test
	void unknownExecutiveRoleIsNotFound() {
		assertThrows(ExecutiveNotFoundException.class,
				() -> service.remove(president.getId(), robotics.getId(), UUID.randomUUID()));
	}

	@Test
	void expiredMemberCannotBecomeAnExecutive() {
		User lapsed = user("Lapsed Lou", "lou");
		Membership expired = memberships.save(new Membership(lapsed, robotics, MembershipStatus.ACTIVE,
				NOW.minus(400, ChronoUnit.DAYS), NOW.minus(1, ChronoUnit.DAYS)));

		assertThrows(ExecutiveRoleConflictException.class, () -> service.assign(president.getId(),
				robotics.getId(), new AssignExecutiveRequest(expired.getId(), "President")));
		assertFalse(isExecutive(lapsed));
	}

	@Test
	void memberWhoseTermHasNotStartedCannotBecomeAnExecutive() {
		User early = user("Early Eve", "eve");
		Membership notYet = memberships.save(new Membership(early, robotics, MembershipStatus.ACTIVE,
				NOW.plus(1, ChronoUnit.DAYS), NOW.plus(100, ChronoUnit.DAYS)));

		assertThrows(ExecutiveRoleConflictException.class, () -> service.assign(president.getId(),
				robotics.getId(), new AssignExecutiveRequest(notYet.getId(), "Treasurer")));
		assertFalse(isExecutive(early));
	}

	@Test
	void membershipTermStartsInclusivelyAndEndsExclusively() {
		Instant start = Instant.parse("2026-02-01T00:00:00Z");
		Instant end = Instant.parse("2026-12-31T12:59:59Z");
		Membership term = new Membership(member, robotics, MembershipStatus.ACTIVE, start, end);

		assertFalse(ExecutiveService.isCurrent(term, start.minusNanos(1000)));
		assertTrue(ExecutiveService.isCurrent(term, start));
		assertTrue(ExecutiveService.isCurrent(term, end.minusNanos(1000)));
		assertFalse(ExecutiveService.isCurrent(term, end));
	}
}
