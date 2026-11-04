package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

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
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

/**
 * Calls the service the way a controller does, with no surrounding transaction and open-in-view off, so a response
 * that still needs lazy data after the service returns would fail here (review #68).
 */
@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
class ExecutiveResponseOutsideTransactionTests {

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

	private Society society;
	private User president;
	private User member;
	private Membership membership;

	@BeforeEach
	void societyWithPresidentAndMember() {
		Role executive = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		society = societies.save(new Society("outside-tx-sailing", "Outside Sailing", "About", SocietyStatus.APPROVED));
		president = users.save(new User("Outside President", "outside.president@tx.test", UserStatus.ACTIVE));
		member = users.save(new User("Outside Member", "outside.member@tx.test", UserStatus.ACTIVE));
		assignments.save(new RoleAssignment(president, executive, society, "President"));
		Instant now = Instant.now();
		membership = memberships.save(new Membership(member, society, MembershipStatus.ACTIVE,
				now.minus(1, ChronoUnit.DAYS), now.plus(100, ChronoUnit.DAYS)));
	}

	@AfterEach
	void cleanUp() {
		assignments.deleteAll(assignments.findAllByUserId(president.getId()));
		assignments.deleteAll(assignments.findAllByUserId(member.getId()));
		memberships.delete(membership);
		societies.delete(society);
		users.deleteAll(List.of(president, member));
	}

	@Test
	void listingReturnsNamesWithoutAnOpenTransaction() {
		List<SocietyExecutiveResponse> executives = service.list(president.getId(), society.getId());

		assertThat(executives).extracting(SocietyExecutiveResponse::displayName).containsExactly("Outside President");
		assertThat(executives.get(0).you()).isTrue();
	}

	@Test
	void assigningReturnsTheNewExecutiveWithoutAnOpenTransaction() {
		SocietyExecutiveResponse treasurer = service.assign(president.getId(), society.getId(),
				new AssignExecutiveRequest(membership.getId(), "Treasurer"));

		assertThat(treasurer.displayName()).isEqualTo("Outside Member");
		assertThat(treasurer.title()).isEqualTo("Treasurer");
		assertThat(treasurer.you()).isFalse();
	}
}
