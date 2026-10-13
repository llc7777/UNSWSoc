package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateSocietyRequest;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.SocietyAlreadyReviewedException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class SocietyReviewTests {

	@Autowired
	private SocietyService service;

	@Autowired
	private UserRepository users;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository roleAssignments;

	private User student;
	private User admin;

	@BeforeEach
	void createUsers() {
		student = users.save(new User("Review Student", "review.student@example.test", UserStatus.ACTIVE));
		admin = users.save(new User("Review Admin", "review.admin@example.test", UserStatus.ACTIVE));
		Role adminRole = roles.findById(RoleName.ADMIN).orElseGet(() -> roles.save(new Role(RoleName.ADMIN)));
		roleAssignments.save(new RoleAssignment(admin, adminRole, null));
	}

	private Society request(String name) {
		return service.request(student.getId(), new CreateSocietyRequest(name, "About " + name));
	}

	@Test
	void adminSeesPendingRequests() {
		Society first = request("Robotics Club");
		Society second = request("Origami Club");

		List<UUID> pending = service.pending(admin.getId()).stream().map(Society::getId).toList();

		assertTrue(pending.containsAll(List.of(first.getId(), second.getId())));
	}

	@Test
	void approveMarksSocietyApproved() {
		Society society = request("Robotics Club");

		Society approved = service.approve(admin.getId(), society.getId());

		assertEquals(SocietyStatus.APPROVED, approved.getStatus());
		assertEquals(admin.getId(), approved.getReviewedBy().getId());
	}

	@Test
	void rejectStoresTrimmedReason() {
		Society society = request("Robotics Club");

		Society rejected = service.reject(admin.getId(), society.getId(), "  Duplicate of RoboSoc ");

		assertEquals(SocietyStatus.REJECTED, rejected.getStatus());
		assertEquals("Duplicate of RoboSoc", rejected.getRejectionReason());
	}

	@Test
	void cannotReviewTwice() {
		Society society = request("Robotics Club");
		service.approve(admin.getId(), society.getId());

		assertThrows(SocietyAlreadyReviewedException.class,
				() -> service.reject(admin.getId(), society.getId(), "Too late"));
	}

	@Test
	void unknownSocietyIsNotFound() {
		assertThrows(SocietyNotFoundException.class, () -> service.approve(admin.getId(), UUID.randomUUID()));
	}

	@Test
	void nonAdminIsRefused() {
		Society society = request("Robotics Club");

		assertThrows(AccessDeniedException.class, () -> service.approve(student.getId(), society.getId()));
		assertThrows(AccessDeniedException.class, () -> service.pending(student.getId()));
	}
}
