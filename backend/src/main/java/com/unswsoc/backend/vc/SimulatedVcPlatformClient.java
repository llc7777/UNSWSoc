package com.unswsoc.backend.vc;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Test mode: an in-memory stand-in for EDU_VC. present() plays the wallet so any outcome can be
 * produced on demand, and every request and result is marked simulated. It follows CredWorks'
 * rules: requests live for 120 seconds and a final result can be fetched only once.
 */
public class SimulatedVcPlatformClient implements VcPlatformClient {

	static final Duration REQUEST_LIFETIME = Duration.ofSeconds(120);
	static final String INSTITUTION_ID = "unsw";

	/** How long an answered but unfetched request is kept before it is dropped. */
	private static final Duration RETENTION = Duration.ofMinutes(10);

	private final Clock clock;
	private final Map<String, SimulatedRequest> requests = new ConcurrentHashMap<>();

	public SimulatedVcPlatformClient(Clock clock) {
		this.clock = clock;
	}

	@Override
	public PresentationRequest startPresentation(PresentationProfile profile, String purpose) {
		Objects.requireNonNull(profile, "profile");
		Instant now = clock.instant();
		requests.values().removeIf(request -> now.isAfter(request.expiresAt().plus(RETENTION)));

		String requestId = UUID.randomUUID().toString();
		Instant expiresAt = now.plus(REQUEST_LIFETIME);
		requests.put(requestId, new SimulatedRequest(profile, expiresAt, null));
		return new PresentationRequest(
				requestId, profile, URI.create("unswsoc-simulated-wallet:" + requestId), expiresAt, true);
	}

	/**
	 * Answers a pending request as the wallet would. studentId is required for a VALID answer to a
	 * profile that discloses it.
	 *
	 * @throws NoSuchElementException if there is no such request (or it was already fetched)
	 * @throws IllegalStateException if the request was already answered or has expired
	 * @throws IllegalArgumentException if a VALID sign-in answer has no student ID
	 */
	public void present(String requestId, SimulatedOutcome outcome, String studentId) {
		Objects.requireNonNull(outcome, "outcome");
		Instant now = clock.instant();
		SimulatedRequest answered = requests.computeIfPresent(requestId, (id, request) -> request.answer(outcome, studentId, now));
		if (answered == null) {
			throw new NoSuchElementException("No pending simulated request with that ID");
		}
	}

	@Override
	public PresentationResult fetchResult(String requestId) {
		SimulatedRequest request = requests.get(requestId);
		if (request == null) {
			// Unknown, or already fetched: a replayed request is refused, never re-served.
			return PresentationResult.refused(PresentationStatus.INVALID, "REQUEST_NOT_FOUND", true);
		}
		if (request.answer() == null && clock.instant().isBefore(request.expiresAt())) {
			return PresentationResult.pending(true);
		}
		if (!requests.remove(requestId, request)) {
			return PresentationResult.refused(PresentationStatus.INVALID, "REQUEST_NOT_FOUND", true);
		}
		return request.answer() == null
				? PresentationResult.refused(PresentationStatus.TIMED_OUT, "SESSION_EXPIRED", true)
				: request.answer().toResult(request.profile());
	}

	private record SimulatedRequest(PresentationProfile profile, Instant expiresAt, Answer answer) {

		SimulatedRequest answer(SimulatedOutcome outcome, String studentId, Instant now) {
			if (answer != null) {
				throw new IllegalStateException("Simulated request was already answered");
			}
			if (!now.isBefore(expiresAt)) {
				throw new IllegalStateException("Simulated request has expired");
			}
			if (outcome == SimulatedOutcome.VALID && profile.disclosesStudentId() && (studentId == null || studentId.isBlank())) {
				throw new IllegalArgumentException("A valid sign-in presentation needs a student ID");
			}
			return new SimulatedRequest(profile, expiresAt, new Answer(outcome, studentId));
		}
	}

	private record Answer(SimulatedOutcome outcome, String studentId) {

		PresentationResult toResult(PresentationProfile profile) {
			if (outcome == SimulatedOutcome.VALID) {
				String disclosedId = profile.disclosesStudentId() ? studentId : null;
				return PresentationResult.valid(new VerifiedClaims(INSTITUTION_ID, disclosedId), true);
			}
			String code = outcome.refusalCode();
			return PresentationResult.refused(RefusalCodes.statusFor(code), code, true);
		}
	}
}
