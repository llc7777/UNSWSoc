package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateSocietyRequest;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.DuplicateSocietyException;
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
class SocietyRequestTests {

	@Autowired
	private SocietyService service;

	@Autowired
	private UserRepository users;

	private User student;
	private User otherStudent;

	@BeforeEach
	void createStudents() {
		student = users.save(new User("Request Student", "request.student@example.test", UserStatus.ACTIVE));
		otherStudent = users.save(new User("Other Student", "other.student@example.test", UserStatus.ACTIVE));
	}

	private Society request(User requester, String name) {
		return service.request(requester.getId(), new CreateSocietyRequest(name, "We build robots"));
	}

	@Test
	void requestStartsPendingWithSlugAndRequester() {
		Society society = request(student, "  Robotics Club! ");

		assertEquals("Robotics Club!", society.getName());
		assertEquals("robotics-club", society.getSlug());
		assertEquals(SocietyStatus.PENDING, society.getStatus());
		assertEquals(student.getId(), society.getRequestedBy().getId());
	}

	@Test
	void duplicateNameIgnoringCaseIsRefused() {
		request(student, "Robotics Club");

		assertThrows(DuplicateSocietyException.class, () -> request(otherStudent, "robotics club"));
	}

	@Test
	void nameWithSameSlugIsRefused() {
		request(student, "Robotics Club");

		assertThrows(DuplicateSocietyException.class, () -> request(otherStudent, "Robotics-Club"));
	}

	@Test
	void studentSeesOnlyTheirOwnRequests() {
		Society mine = request(student, "Robotics Club");
		request(otherStudent, "Origami Club");

		List<Society> requests = service.requestsBy(student.getId());

		assertEquals(1, requests.size());
		assertEquals(mine.getId(), requests.get(0).getId());
	}

	@Test
	void unknownUserIsRefused() {
		assertThrows(AccessDeniedException.class,
				() -> service.request(UUID.randomUUID(), new CreateSocietyRequest("Ghost Club", "Boo")));
	}
}
