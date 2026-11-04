package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.unswsoc.backend.dto.EventRequest;
import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.InvalidEventException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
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
class EventServiceTests {

	private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

	@Autowired
	private EventService service;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private EventRepository events;

	@Autowired
	private EventRegistrationRepository registrations;

	@Autowired
	private UserRepository users;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository assignments;

	private Society robotics;
	private User executive;
	private User student;

	@BeforeEach
	void createSocietyWithExecutive() {
		robotics = societies.save(new Society("robotics", "Robotics Club", "We build robots", SocietyStatus.APPROVED));
		executive = users.save(new User("Event Exec", "event.exec@example.test", UserStatus.ACTIVE));
		student = users.save(new User("Event Student", "event.student@example.test", UserStatus.ACTIVE));
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(executive, role, robotics));
	}

	private static EventRequest buildNight(Instant startsAt, Instant endsAt) {
		return new EventRequest(" Robotics Build Night ", " Ainsworth J17, Room 203 ", startsAt, endsAt, 40,
				EventEligibility.ALL_STUDENTS);
	}

	private static EventRequest buildNight() {
		Instant starts = NOW.plus(3, ChronoUnit.DAYS);
		return buildNight(starts, starts.plus(3, ChronoUnit.HOURS));
	}

	@Test
	void executiveCreatesAPublishedEventThatShowsOnTheSocietyPage() {
		EventResponse created = service.create(executive.getId(), robotics.getId(), buildNight());

		assertEquals("Robotics Build Night", created.title());
		assertEquals("Ainsworth J17, Room 203", created.location());
		assertEquals(40, created.capacity());
		assertEquals(EventEligibility.ALL_STUDENTS, created.eligibility());
		assertEquals(EventStatus.PUBLISHED, created.status());
		assertEquals(0, created.registeredCount());
		assertEquals(List.of(created.eventId()),
				service.list(robotics.getId()).stream().map(EventResponse::eventId).toList());
	}

	@Test
	void twoEventsWithTheSameTitleGetDifferentSlugs() {
		EventResponse first = service.create(executive.getId(), robotics.getId(), buildNight());
		EventResponse second = service.create(executive.getId(), robotics.getId(), buildNight());

		String firstSlug = events.findById(first.eventId()).orElseThrow().getSlug();
		String secondSlug = events.findById(second.eventId()).orElseThrow().getSlug();
		assertTrue(firstSlug.startsWith("robotics-robotics-build-night-"));
		assertNotEquals(firstSlug, secondSlug);
	}

	@Test
	void studentCannotCreateAnEventAndNothingIsSaved() {
		assertThrows(NotSocietyExecutiveException.class,
				() -> service.create(student.getId(), robotics.getId(), buildNight()));
		assertEquals(0, events.findAllBySocietyId(robotics.getId()).size());
	}

	@Test
	void executiveOfAnotherSocietyCannotCreateItsEvents() {
		Society chess = societies.save(new Society("chess", "Chess Club", "We play chess", SocietyStatus.APPROVED));

		assertThrows(NotSocietyExecutiveException.class,
				() -> service.create(executive.getId(), chess.getId(), buildNight()));
		assertEquals(0, events.findAllBySocietyId(chess.getId()).size());
	}

	@Test
	void anEventMustEndAfterItStartsAndStartInTheFuture() {
		Instant starts = NOW.plus(3, ChronoUnit.DAYS);

		assertThrows(InvalidEventException.class,
				() -> service.create(executive.getId(), robotics.getId(), buildNight(starts, starts)));
		assertThrows(InvalidEventException.class, () -> service.create(executive.getId(), robotics.getId(),
				buildNight(NOW.minus(1, ChronoUnit.HOURS), NOW.plus(1, ChronoUnit.HOURS))));
		assertEquals(0, events.findAllBySocietyId(robotics.getId()).size());
	}

	private Event event(String slug, int startsInDays, EventStatus status) {
		Instant starts = NOW.plus(startsInDays, ChronoUnit.DAYS);
		return events.save(new Event(slug, robotics, slug, "", "Ainsworth J17", starts, starts.plus(2, ChronoUnit.HOURS),
				40, EventEligibility.MEMBERS_ONLY, status));
	}

	@Test
	void listsTheSocietysEventsSoonestFirstWithPlacesTakenAndNoDrafts() {
		Event later = event("hackathon", 10, EventStatus.PUBLISHED);
		event("build-night", 2, EventStatus.PUBLISHED);
		event("old-social", -30, EventStatus.COMPLETED);
		event("draft", 5, EventStatus.DRAFT);
		User going = users.save(new User("Going", "going@example.test", UserStatus.ACTIVE));
		User left = users.save(new User("Left", "left@example.test", UserStatus.ACTIVE));
		registrations.save(new EventRegistration(going, later, EventRegistrationStatus.REGISTERED, NOW));
		registrations.save(new EventRegistration(left, later, EventRegistrationStatus.CANCELLED, NOW));

		List<EventResponse> listed = service.list(robotics.getId());

		assertEquals(List.of("old-social", "build-night", "hackathon"),
				listed.stream().map(EventResponse::title).toList());
		assertEquals(1, listed.get(2).registeredCount());
		assertEquals(40, listed.get(2).capacity());
		assertEquals(EventEligibility.MEMBERS_ONLY, listed.get(2).eligibility());
	}

	@Test
	void aSocietyThatIsNotApprovedHasNoEventsPage() {
		Society pending = societies.save(new Society("pending", "Pending Club", "Waiting", SocietyStatus.PENDING));

		assertThrows(SocietyNotFoundException.class, () -> service.list(pending.getId()));
	}
}
