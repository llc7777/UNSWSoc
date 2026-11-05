package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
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
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.EventHasNonMembersException;
import com.unswsoc.backend.exception.EventLockedException;
import com.unswsoc.backend.exception.EventNotFoundException;
import com.unswsoc.backend.exception.InvalidEventException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.exception.SocietySuspendedException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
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
	private MembershipRepository memberships;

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

	private void register(Event event, String email) {
		User user = users.save(new User(email, email, UserStatus.ACTIVE));
		registrations.save(new EventRegistration(user, event, EventRegistrationStatus.REGISTERED, NOW));
	}

	@Test
	void executiveEditsAnEventAndTheChangeIsTimestamped() {
		EventResponse created = service.create(executive.getId(), robotics.getId(), buildNight());
		assertNull(created.changedAt());
		Instant starts = NOW.plus(5, ChronoUnit.DAYS);

		EventResponse edited = service.update(executive.getId(), robotics.getId(), created.eventId(),
				new EventRequest(" Build Night (moved) ", "Library L5", starts, starts.plus(2, ChronoUnit.HOURS), 60,
						EventEligibility.MEMBERS_ONLY));

		assertEquals("Build Night (moved)", edited.title());
		assertEquals("Library L5", edited.location());
		assertEquals(starts, edited.startsAt());
		assertEquals(60, edited.capacity());
		assertEquals(EventEligibility.MEMBERS_ONLY, edited.eligibility());
		assertNotNull(edited.changedAt());
		assertEquals("Build Night (moved)", service.list(robotics.getId()).get(0).title());
	}

	@Test
	void capacityCannotDropBelowTheStudentsAlreadyRegistered() {
		Event event = event("full-night", 3, EventStatus.PUBLISHED);
		register(event, "one@example.test");
		register(event, "two@example.test");
		Instant starts = event.getStartsAt();

		assertThrows(InvalidEventException.class, () -> service.update(executive.getId(), robotics.getId(),
				event.getId(), new EventRequest("Full night", "Ainsworth J17", starts, event.getEndsAt(), 1,
						EventEligibility.MEMBERS_ONLY)));
		assertEquals(40, events.findById(event.getId()).orElseThrow().getCapacity());
	}

	@Test
	void studentAndOtherSocietysExecutiveCannotEditOrCancel() {
		Event event = event("guarded", 3, EventStatus.PUBLISHED);
		Society chess = societies.save(new Society("chess", "Chess Club", "We play chess", SocietyStatus.APPROVED));

		assertThrows(NotSocietyExecutiveException.class,
				() -> service.update(student.getId(), robotics.getId(), event.getId(), buildNight()));
		assertThrows(NotSocietyExecutiveException.class,
				() -> service.cancel(student.getId(), robotics.getId(), event.getId()));
		// An executive of chess can't reach robotics' event through chess's address either
		assertThrows(EventNotFoundException.class,
				() -> assignAndCancel(chess, event));
		assertEquals(EventStatus.PUBLISHED, events.findById(event.getId()).orElseThrow().getStatus());
	}

	private void assignAndCancel(Society chess, Event event) {
		User chessExec = users.save(new User("Chess Exec", "chess.exec@example.test", UserStatus.ACTIVE));
		assignments.save(new RoleAssignment(chessExec, roles.findById(RoleName.EXECUTIVE).orElseThrow(), chess));
		service.cancel(chessExec.getId(), chess.getId(), event.getId());
	}

	@Test
	void executiveCancelsAnEventAndRegistrationsAreKept() {
		Event event = event("called-off", 3, EventStatus.PUBLISHED);
		register(event, "kept@example.test");

		EventResponse cancelled = service.cancel(executive.getId(), robotics.getId(), event.getId());

		assertEquals(EventStatus.CANCELLED, cancelled.status());
		assertNotNull(cancelled.changedAt());
		assertEquals(1, cancelled.registeredCount());
		// Cancelling again is not an error, and a cancelled event can't be edited
		assertEquals(EventStatus.CANCELLED,
				service.cancel(executive.getId(), robotics.getId(), event.getId()).status());
		assertThrows(EventLockedException.class,
				() -> service.update(executive.getId(), robotics.getId(), event.getId(), buildNight()));
	}

	@Test
	void anEventThatHasStartedCanNoLongerBeEditedOrCancelled() {
		Event started = event("started", -1, EventStatus.PUBLISHED);

		assertThrows(EventLockedException.class,
				() -> service.update(executive.getId(), robotics.getId(), started.getId(), buildNight()));
		assertThrows(EventLockedException.class,
				() -> service.cancel(executive.getId(), robotics.getId(), started.getId()));
	}

	private Event openToAll(String slug) {
		Instant starts = NOW.plus(3, ChronoUnit.DAYS);
		return events.save(new Event(slug, robotics, slug, "", "Ainsworth J17", starts, starts.plus(2, ChronoUnit.HOURS),
				40, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED));
	}

	private EventRequest membersOnlyVersionOf(Event event) {
		return new EventRequest(event.getTitle(), event.getLocation(), event.getStartsAt(), event.getEndsAt(),
				event.getCapacity(), EventEligibility.MEMBERS_ONLY);
	}

	@Test
	void anEventCantBeMadeMembersOnlyWhileNonMembersAreRegistered() {
		Event open = openToAll("open-day");
		register(open, "not.a.member@example.test");

		assertThrows(EventHasNonMembersException.class,
				() -> service.update(executive.getId(), robotics.getId(), open.getId(), membersOnlyVersionOf(open)));
		assertEquals(EventEligibility.ALL_STUDENTS, events.findById(open.getId()).orElseThrow().getEligibility());
	}

	@Test
	void anEventCanBeMadeMembersOnlyWhenEveryoneRegisteredIsAMember() {
		Event open = openToAll("open-day");
		User member = users.save(new User("Member", "member@example.test", UserStatus.ACTIVE));
		memberships.save(new Membership(member, robotics, MembershipStatus.ACTIVE, NOW.minus(30, ChronoUnit.DAYS),
				NOW.plus(300, ChronoUnit.DAYS)));
		registrations.save(new EventRegistration(member, open, EventRegistrationStatus.REGISTERED, NOW));
		// Someone who dropped out doesn't hold a place, so they don't count
		User dropped = users.save(new User("Dropped", "dropped@example.test", UserStatus.ACTIVE));
		registrations.save(new EventRegistration(dropped, open, EventRegistrationStatus.CANCELLED, NOW));

		EventResponse edited = service.update(executive.getId(), robotics.getId(), open.getId(),
				membersOnlyVersionOf(open));

		assertEquals(EventEligibility.MEMBERS_ONLY, edited.eligibility());
	}

	@Test
	void aSuspendedSocietysEventsArePausedButStillListed() {
		Event event = event("paused", 3, EventStatus.PUBLISHED);
		robotics.suspend("Paused for review", NOW);
		societies.saveAndFlush(robotics);

		assertThrows(SocietySuspendedException.class,
				() -> service.create(executive.getId(), robotics.getId(), buildNight()));
		assertThrows(SocietySuspendedException.class,
				() -> service.update(executive.getId(), robotics.getId(), event.getId(), buildNight()));
		assertThrows(SocietySuspendedException.class,
				() -> service.cancel(executive.getId(), robotics.getId(), event.getId()));
		assertEquals(EventStatus.PUBLISHED, events.findById(event.getId()).orElseThrow().getStatus());
		assertEquals(1, service.list(robotics.getId()).size());
	}
}
