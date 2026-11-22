package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.exception.SignInUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

class SignInAdmissionTest {

	private static final Instant NOW = Instant.parse("2026-10-22T00:00:00Z");
	private final Clock clock = mock(Clock.class);

	private SignInAdmission admission(int capacity, int startsPerMinute, boolean enabled) {
		when(clock.instant()).thenReturn(NOW);
		return new SignInAdmission(clock,
				new SignInAdmissionProperties(capacity, startsPerMinute, Duration.ofSeconds(5), Duration.ofMinutes(10)), enabled);
	}

	@Test
	void capacityBoundsEvenUnconfirmedUpstreamStarts() {
		var admission = admission(1, 10, true);
		admission.reserve();
		assertThatThrownBy(admission::reserve).isInstanceOfSatisfying(SignInUnavailableException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
			assertThat(e.retryAfterSeconds()).isEqualTo(720);
		});
		when(clock.instant()).thenReturn(NOW.plusSeconds(720));
		assertThat(admission.reserve()).isNotNull();
	}

	@Test
	void abandonedAllocationsRemainCountedThroughRemoteRetention() {
		var admission = admission(1, 10, true);
		var ticket = admission.reserve();
		admission.started(ticket, NOW.plusSeconds(240));
		when(clock.instant()).thenReturn(NOW.plusSeconds(720));
		assertThatThrownBy(admission::reserve).isInstanceOf(SignInUnavailableException.class);
		when(clock.instant()).thenReturn(NOW.plusSeconds(840));
		assertThat(admission.reserve()).isNotNull();
	}

	@Test
	void rollingRateLimitRecoversAtItsBoundary() {
		var admission = admission(10, 1, true);
		admission.reserve();
		assertThatThrownBy(admission::reserve).isInstanceOfSatisfying(SignInUnavailableException.class, e -> {
			assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
			assertThat(e.retryAfterSeconds()).isEqualTo(60);
		});
		when(clock.instant()).thenReturn(NOW.plusSeconds(60));
		assertThat(admission.reserve()).isNotNull();
	}

	@Test
	void concurrentBrowsersCannotOverbookCapacity() throws Exception {
		var admission = admission(3, 100, true);
		int accepted = 0;
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var results = new ArrayList<Future<Boolean>>();
			for (int i = 0; i < 20; i++) {
				results.add(pool.submit(() -> {
					try {
						admission.reserve();
						return true;
					} catch (SignInUnavailableException e) {
						return false;
					}
				}));
			}
			for (var result : results) {
				if (result.get()) {
					accepted++;
				}
			}
		}
		assertThat(accepted).isEqualTo(3);
	}

	@Test
	void simulationDoesNotConsumeRealRuntimeCapacity() {
		var admission = admission(1, 1, false);
		for (int i = 0; i < 100; i++) {
			assertThat(admission.reserve()).isNull();
		}
		assertThat(admission.browserCooldown()).isZero();
	}

	@Test
	void retryAfterRoundsUpFractionalSeconds() {
		assertThat(SignInAdmission.secondsUntil(NOW, NOW.plusMillis(1500))).isEqualTo(2);
	}
}
