package com.unswsoc.backend.vc;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.UUID;

/** Test double only. Production always uses RedisVcRequestStore. */
public class TestVcRequestStore implements VcRequestStore {

	private final Map<String, Entry> entries = new HashMap<>();

	@Override
	public synchronized void create(String requestId, Request request) {
		if (entries.putIfAbsent(requestId, new Entry(request)) != null) {
			throw new IllegalStateException("Presentation request already exists");
		}
	}

	@Override
	public synchronized Claim claim(String requestId, Instant now, Duration lease) {
		Entry entry = entries.get(requestId);
		if (entry == null || "COMPLETED".equals(entry.state)) {
			return new Claim(State.MISSING, null, null);
		}
		if (!now.isBefore(entry.request.expiresAt())) {
			return new Claim(State.EXPIRED, null, null);
		}
		if ("PROCESSING".equals(entry.state)) {
			if (now.isBefore(entry.until)) {
				return new Claim(State.BUSY, null, null);
			}
			entry.state = "UNCERTAIN";
		}
		if ("UNCERTAIN".equals(entry.state)) {
			return new Claim(State.UNCERTAIN, null, null);
		}
		entry.state = "PROCESSING";
		entry.owner = UUID.randomUUID().toString();
		Instant leaseEnd = now.plus(lease);
		entry.until = leaseEnd.isBefore(entry.request.expiresAt()) ? leaseEnd : entry.request.expiresAt();
		return new Claim(State.CLAIMED, entry.owner, entry.request);
	}

	@Override
	public synchronized boolean release(String requestId, String owner, Instant now) {
		return transition(requestId, owner, now, "PENDING");
	}

	@Override
	public synchronized boolean complete(String requestId, String owner, Instant now) {
		return transition(requestId, owner, now, "COMPLETED");
	}

	@Override
	public synchronized void uncertain(String requestId, String owner, Instant now) {
		transition(requestId, owner, now, "UNCERTAIN");
	}

	@Override
	public synchronized void answer(String requestId, SimulatedOutcome outcome, String studentId, Instant now) {
		Entry entry = entries.get(requestId);
		if (entry == null || "COMPLETED".equals(entry.state)) {
			throw new NoSuchElementException("No pending simulated request with that ID");
		}
		Request request = entry.request;
		if (!request.simulated()) {
			throw new NoSuchElementException("No pending simulated request with that ID");
		}
		boolean answerable = "PENDING".equals(entry.state)
				|| ("PROCESSING".equals(entry.state) && now.isBefore(entry.until));
		if (!answerable || request.outcome() != null || !now.isBefore(request.expiresAt())) {
			throw new IllegalStateException("Simulated request was already answered or has expired");
		}
		if (outcome == SimulatedOutcome.VALID && request.profile().disclosesStudentId()
				&& (studentId == null || studentId.isBlank())) {
			throw new IllegalArgumentException("A valid sign-in presentation needs a student ID");
		}
		String disclosed = outcome == SimulatedOutcome.VALID && request.profile().disclosesStudentId() ? studentId : null;
		entry.request = new Request(request.profile(), request.startedAt(), request.expiresAt(), true,
				null, null, outcome, disclosed);
	}

	private boolean transition(String id, String owner, Instant now, String state) {
		Entry entry = entries.get(id);
		if (entry == null || !"PROCESSING".equals(entry.state) || !owner.equals(entry.owner)) {
			return false;
		}
		if (!now.isBefore(entry.until) || !now.isBefore(entry.request.expiresAt())) {
			entry.state = "UNCERTAIN";
			return false;
		}
		entry.state = state;
		return true;
	}

	private static final class Entry {
		private Request request;
		private String state = "PENDING";
		private String owner;
		private Instant until;

		Entry(Request request) {
			this.request = request;
		}
	}
}
