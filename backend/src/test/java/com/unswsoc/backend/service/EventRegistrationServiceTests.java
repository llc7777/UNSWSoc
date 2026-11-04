package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.dto.MyEventResponse;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.AlreadyRegisteredException;
import com.unswsoc.backend.exception.EventFullException;
import com.unswsoc.backend.exception.EventLockedException;
import com.unswsoc.backend.exception.EventNotFoundException;
import com.unswsoc.backend.exception.NotActiveMemberException;
import com.unswsoc.backend.exception.NotRegisteredException;
import com.unswsoc.backend.exception.SocietySuspendedException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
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
class EventRegistrationServiceTests {

	private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);

	@Autowired
	private EventRegistrationService service;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private EventRepository events;

	@Autowired
	private EventRegistrationRepository registrations;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private UserRepository users;

	private Society robotics;
	private User member;
	private User student;

	@BeforeEach
	void createSocietyWithMember() {
		robotics = societies.save(new Society("robotics", "Robotics Club", "We build robots", SocietyStatus.APPROVED));
		member = users.save(new User("Member", "reg.member@example.test", UserStatus.ACTIVE));
		student = users.save(new User("Student", "reg.student@example.test", UserStatus.ACTIVE));
		memberships.save(new Membership(member, robotics, MembershipStatus.ACTIVE, NOW.minus(30, ChronoUnit.DAYS),
				NOW.plus(300, ChronoUnit.DAYS)));
	}

	private Event event(String slug, int startsInDays, int capacity, EventEligibility eligibility, EventStatus status) {
		Instant starts = NOW.plus(startsInDays, ChronoUnit.DAYS);
		return events.save(new Event(slug, robotics, slug, "", "Ainsworth J17", starts, starts.plus(2, ChronoUnit.HOURS),
				capacity, eligibility, status));
	}

	private Event membersOnly(String slug) {
		return event(slug, 3, 40, EventEligibility.MEMBERS_ONLY, EventStatus.PUBLISHED);
	}

	@Test
	void anActiveMemberRegistersAndTakesAPlace() {
		Event night = membersOnly("build-night");

		EventResponse registered = service.register(member.getId(), robotics.getId(), night.getId());

		assertEquals(1, registered.registeredCount());
		assertEquals(EventRegistrationStatus.REGISTERED,
				registrations.findByEventIdAndUserId(night.getId(), member.getId()).orElseThrow().getStatus());
	}

	@Test
	void aMembersOnlyEventRefusesSomeoneWhoIsNotAnActiveMember() {
		Event night = membersOnly("build-night");
		User lapsed = users.save(new User("Lapsed", "reg.lapsed@example.test", UserStatus.ACTIVE));
		memberships.save(new Membership(lapsed, robotics, MembershipStatus.EXPIRED, NOW.minus(400, ChronoUnit.DAYS),
				NOW.minus(30, ChronoUnit.DAYS)));

		assertThrows(NotActiveMemberException.class,
				() -> service.register(student.getId(), robotics.getId(), night.getId()));
		assertThrows(NotActiveMemberException.class,
				() -> service.register(lapsed.getId(), robotics.getId(), night.getId()));
		assertEquals(0, registrations.findAllByEventId(night.getId()).size());
	}

	@Test
	void anEventForAllStudentsTakesStudentsWhoAreNotMembers() {
		Event open = event("open-day", 3, 40, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED);

		assertEquals(1, service.register(student.getId(), robotics.getId(), open.getId()).registeredCount());
	}

	@Test
	void registeringTwiceIsRefused() {
		Event night = membersOnly("build-night");
		service.register(member.getId(), robotics.getId(), night.getId());

		assertThrows(AlreadyRegisteredException.class,
				() -> service.register(member.getId(), robotics.getId(), night.getId()));
	}

	@Test
	void aFullEventTakesNoMore() {
		Event small = event("small", 3, 1, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED);
		service.register(member.getId(), robotics.getId(), small.getId());

		assertThrows(EventFullException.class,
				() -> service.register(student.getId(), robotics.getId(), small.getId()));
	}

	@Test
	void aStudentWhoDroppedOutCanRegisterAgain() {
		Event night = membersOnly("build-night");
		registrations.save(new EventRegistration(member, night, EventRegistrationStatus.CANCELLED,
				NOW.minus(1, ChronoUnit.DAYS)));

		assertEquals(1, service.register(member.getId(), robotics.getId(), night.getId()).registeredCount());
		assertEquals(1, registrations.findAllByEventId(night.getId()).size());
	}

	@Test
	void cancelledStartedAndOtherSocietiesEventsCannotBeRegisteredFor() {
		Event cancelled = event("called-off", 3, 40, EventEligibility.ALL_STUDENTS, EventStatus.CANCELLED);
		Event started = event("started", -1, 40, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED);
		Society chess = societies.save(new Society("chess", "Chess Club", "We play chess", SocietyStatus.APPROVED));

		assertThrows(EventLockedException.class,
				() -> service.register(member.getId(), robotics.getId(), cancelled.getId()));
		assertThrows(EventLockedException.class,
				() -> service.register(member.getId(), robotics.getId(), started.getId()));
		assertThrows(EventNotFoundException.class,
				() -> service.register(member.getId(), chess.getId(), cancelled.getId()));
	}

	@Test
	void theDashboardListsUpcomingRegisteredEventsAndShowsTheyWereCancelled() {
		Event later = membersOnly("later");
		Event sooner = event("sooner", 1, 40, EventEligibility.MEMBERS_ONLY, EventStatus.PUBLISHED);
		Event past = event("past", -10, 40, EventEligibility.MEMBERS_ONLY, EventStatus.COMPLETED);
		Event dropped = membersOnly("dropped");
		service.register(member.getId(), robotics.getId(), later.getId());
		service.register(member.getId(), robotics.getId(), sooner.getId());
		registrations.save(new EventRegistration(member, past, EventRegistrationStatus.REGISTERED,
				NOW.minus(11, ChronoUnit.DAYS)));
		registrations.save(new EventRegistration(member, dropped, EventRegistrationStatus.CANCELLED, NOW));
		// An executive calls off the later one, as H18CBANANA-21's cancel does
		later.cancel(NOW);

		List<MyEventResponse> mine = service.mine(member.getId());

		assertEquals(List.of("sooner", "later"), mine.stream().map(MyEventResponse::title).toList());
		assertEquals(EventStatus.CANCELLED, mine.get(1).status());
		assertEquals(NOW, mine.get(1).changedAt());
		assertEquals("Robotics Club", mine.get(0).societyName());
	}

	@Test
	void aSuspendedSocietysEventsTakeNoRegistrations() {
		Event night = membersOnly("build-night");
		robotics.suspend("Paused for review", NOW);
		societies.saveAndFlush(robotics);

		assertThrows(SocietySuspendedException.class,
				() -> service.register(member.getId(), robotics.getId(), night.getId()));
		assertEquals(0, registrations.findAllByEventId(night.getId()).size());
	}

	@Test
	void cancellingReleasesThePlaceForSomeoneElse() {
		Event small = event("small", 3, 1, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED);
		service.register(member.getId(), robotics.getId(), small.getId());

		EventResponse released = service.cancel(member.getId(), robotics.getId(), small.getId());

		assertEquals(0, released.registeredCount());
		assertEquals(1, service.register(student.getId(), robotics.getId(), small.getId()).registeredCount());
		assertEquals(List.of(), service.mine(member.getId()));
	}

	@Test
	void cancellingTwiceIsNotAnErrorAndTheStudentCanRegisterAgain() {
		Event night = membersOnly("build-night");
		service.register(member.getId(), robotics.getId(), night.getId());
		service.cancel(member.getId(), robotics.getId(), night.getId());

		assertEquals(0, service.cancel(member.getId(), robotics.getId(), night.getId()).registeredCount());
		assertEquals(1, service.register(member.getId(), robotics.getId(), night.getId()).registeredCount());
	}

	@Test
	void aRegistrationCantBeCancelledOnceTheEventStarts() {
		Event started = event("started", -1, 40, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED);
		registrations.save(new EventRegistration(member, started, EventRegistrationStatus.REGISTERED,
				NOW.minus(2, ChronoUnit.DAYS)));

		assertThrows(EventLockedException.class,
				() -> service.cancel(member.getId(), robotics.getId(), started.getId()));
		assertEquals(EventRegistrationStatus.REGISTERED,
				registrations.findByEventIdAndUserId(started.getId(), member.getId()).orElseThrow().getStatus());
	}

	@Test
	void aRegistrationForAnEventTheSocietyCancelledCanBeCleared() {
		Event calledOff = event("called-off", 3, 40, EventEligibility.ALL_STUDENTS, EventStatus.CANCELLED);
		registrations.save(new EventRegistration(member, calledOff, EventRegistrationStatus.REGISTERED, NOW));

		service.cancel(member.getId(), robotics.getId(), calledOff.getId());

		assertEquals(List.of(), service.mine(member.getId()));
	}

	@Test
	void cancellingWithoutARegistrationSaysSo() {
		Event night = membersOnly("build-night");

		assertThrows(NotRegisteredException.class,
				() -> service.cancel(student.getId(), robotics.getId(), night.getId()));
	}
}
