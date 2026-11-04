package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.exception.EventFullException;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Two students taking the last place of an event at the same moment, in real overlapping transactions. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(EventRegistrationService.class)
class EventRegistrationConcurrencyTests {

	@TestConfiguration
	static class SystemClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.systemUTC();
		}
	}

	@Autowired
	private EventRegistrationService service;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private EventRepository events;

	@Autowired
	private EventRegistrationRepository registrations;

	private Society society;
	private Event lastPlace;
	private User first;
	private User second;

	@BeforeEach
	void eventWithOnePlace() {
		society = societies.save(new Society("race-robotics", "Race Robotics", "About", SocietyStatus.APPROVED));
		Instant starts = Instant.now().plus(3, ChronoUnit.DAYS);
		lastPlace = events.save(new Event("race-robotics-build-night", society, "Build Night", "", "J17", starts,
				starts.plus(2, ChronoUnit.HOURS), 1, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED));
		first = users.save(new User("First Student", "first.student@race.test", UserStatus.ACTIVE));
		second = users.save(new User("Second Student", "second.student@race.test", UserStatus.ACTIVE));
	}

	@AfterEach
	void cleanUp() {
		registrations.deleteAll(registrations.findAllByEventId(lastPlace.getId()));
		events.delete(lastPlace);
		societies.delete(society);
		users.deleteAll(List.of(first, second));
	}

	@Test
	void onlyOneOfTwoSimultaneousStudentsGetsTheLastPlace() throws Exception {
		CyclicBarrier together = new CyclicBarrier(2);
		List<CompletableFuture<?>> attempts = new ArrayList<>();
		for (User student : List.of(first, second)) {
			attempts.add(CompletableFuture.runAsync(() -> {
				await(together);
				service.register(student.getId(), society.getId(), lastPlace.getId());
			}));
		}

		int registered = 0;
		int full = 0;
		for (CompletableFuture<?> attempt : attempts) {
			try {
				attempt.get(10, TimeUnit.SECONDS);
				registered++;
			} catch (ExecutionException e) {
				assertThat(e.getCause()).isInstanceOf(EventFullException.class);
				full++;
			}
		}

		assertThat(registered).isEqualTo(1);
		assertThat(full).isEqualTo(1);
		assertThat(registrations.countByEventIdAndStatus(lastPlace.getId(), EventRegistrationStatus.REGISTERED))
				.isEqualTo(1);
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
