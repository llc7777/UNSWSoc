package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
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

	private Society robotics;

	@BeforeEach
	void createSociety() {
		robotics = societies.save(new Society("robotics", "Robotics Club", "We build robots", SocietyStatus.APPROVED));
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
