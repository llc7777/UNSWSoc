package com.unswsoc.backend.service;

import com.unswsoc.backend.exception.SignInUnavailableException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.springframework.http.HttpStatus;

/** Bounds upstream allocations, including ambiguous starts and abandoned browser sessions. */
public class SignInAdmission {

	private static final Duration REQUEST_LIFETIME = Duration.ofMinutes(2);
	private static final Duration RATE_WINDOW = Duration.ofMinutes(1);
	private final Clock clock;
	private final SignInAdmissionProperties limits;
	private final boolean enabled;
	private final Map<UUID, Instant> outstanding = new HashMap<>();
	private final ArrayDeque<Instant> starts = new ArrayDeque<>();

	public SignInAdmission(Clock clock, SignInAdmissionProperties limits, boolean enabled) {
		this.clock = clock;
		this.limits = limits;
		this.enabled = enabled;
	}

	public Duration browserCooldown() {
		return enabled ? limits.browserCooldown() : Duration.ZERO;
	}

	public synchronized UUID reserve() {
		if (!enabled) {
			return null;
		}
		Instant now = clock.instant();
		outstanding.values().removeIf(deadline -> !now.isBefore(deadline));
		while (!starts.isEmpty() && !now.isBefore(starts.peekFirst().plus(RATE_WINDOW))) {
			starts.removeFirst();
		}
		if (outstanding.size() >= limits.maxOutstanding()) {
			Instant available = outstanding.values().stream().min(Instant::compareTo).orElseThrow();
			throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, secondsUntil(now, available));
		}
		if (starts.size() >= limits.startsPerMinute()) {
			throw new SignInUnavailableException(HttpStatus.TOO_MANY_REQUESTS,
					secondsUntil(now, starts.peekFirst().plus(RATE_WINDOW)));
		}
		UUID ticket = UUID.randomUUID();
		// A timeout may have created a remote session. Keep its slot even if start throws.
		outstanding.put(ticket, now.plus(REQUEST_LIFETIME).plus(limits.retention()));
		starts.addLast(now);
		return ticket;
	}

	public synchronized void started(UUID ticket, Instant expiresAt) {
		if (ticket != null) {
			outstanding.computeIfPresent(ticket, (id, deadline) -> {
				Instant remoteDeadline = expiresAt.plus(limits.retention());
				return deadline.isAfter(remoteDeadline) ? deadline : remoteDeadline;
			});
		}
	}

	static long secondsUntil(Instant now, Instant deadline) {
		return Math.max(1, (Duration.between(now, deadline).toMillis() + 999) / 1000);
	}
}
