package com.unswsoc.backend.vc;

import java.time.Duration;
import java.time.Instant;

/** Shared presentation state; a claim fences every destructive provider call. */
public interface VcRequestStore {

	void create(String requestId, Request request);

	Claim claim(String requestId, Instant now, Duration lease);

	boolean release(String requestId, String owner, Instant now);

	boolean complete(String requestId, String owner, Instant now);

	void uncertain(String requestId, String owner, Instant now);

	void answer(String requestId, SimulatedOutcome outcome, String studentId, Instant now);

	enum State { CLAIMED, BUSY, MISSING, EXPIRED, UNCERTAIN }

	record Claim(State state, String owner, Request request) {

		@Override
		public String toString() {
			return "Claim[state=" + state + ", redacted]";
		}
	}

	record Request(PresentationProfile profile, Instant startedAt, Instant expiresAt, boolean simulated,
			String remoteSessionId, String capability, SimulatedOutcome outcome, String studentId) {

		@Override
		public String toString() {
			return "VcRequest[redacted]";
		}
	}
}
