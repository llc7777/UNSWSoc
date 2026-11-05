package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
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
import com.unswsoc.backend.exception.EventLockedException;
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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** Registrations racing each other, and racing the event's start, in real overlapping transactions. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(EventRegistrationService.class)
class EventRegistrationConcurrencyTests {

	/** A clock the test can move forward while a registration is waiting for a lock. */
	static final class MovableClock extends Clock {

		private volatile Instant instant = Instant.now();

		void set(Instant to) {
			instant = to;
		}

		@Override
		public Instant instant() {
			return instant;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}

	private static final MovableClock CLOCK = new MovableClock();

	@TestConfiguration
	static class TestClock {
		@Bean
		@Primary
		Clock clock() {
			return CLOCK;
		}
	}

	@Autowired
	private PlatformTransactionManager transactions;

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
		CLOCK.set(Instant.now());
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

	@Test
	void aRegistrationThatWaitsPastTheStartForTheLockIsRefused() throws Exception {
		Instant starts = lastPlace.getStartsAt();
		CLOCK.set(starts.minusSeconds(1));
		CountDownLatch locked = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		// An edit, say, holding the event's row lock
		CompletableFuture<?> holder = CompletableFuture.runAsync(() -> new TransactionTemplate(transactions)
				.executeWithoutResult(status -> {
					events.findByIdAndSocietyId(lastPlace.getId(), society.getId()).orElseThrow();
					locked.countDown();
					await(release);
				}));
		assertThat(locked.await(10, TimeUnit.SECONDS)).isTrue();

		// One second before the start, so registration was still open when the student clicked
		CompletableFuture<?> registering = CompletableFuture.runAsync(
				() -> service.register(first.getId(), society.getId(), lastPlace.getId()));
		Thread.sleep(500);
		assertThat(registering).isNotDone();
		// The event starts while the registration waits, then the lock is released
		CLOCK.set(starts.plusSeconds(1));
		release.countDown();
		holder.get(10, TimeUnit.SECONDS);

		ExecutionException refused = assertThrows(ExecutionException.class,
				() -> registering.get(10, TimeUnit.SECONDS));
		assertThat(refused.getCause()).isInstanceOf(EventLockedException.class);
		assertThat(registrations.countByEventIdAndStatus(lastPlace.getId(), EventRegistrationStatus.REGISTERED))
				.isZero();
	}

	private static void await(CountDownLatch latch) {
		try {
			assertThat(latch.await(10, TimeUnit.SECONDS)).isTrue();
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
