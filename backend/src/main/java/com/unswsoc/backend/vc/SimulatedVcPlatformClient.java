package com.unswsoc.backend.vc;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/** Shared test wallet. Its state has the same expiry and fencing as a real presentation. */
public class SimulatedVcPlatformClient implements VcPlatformClient {

	static final Duration REQUEST_LIFETIME = Duration.ofSeconds(120);
	static final String INSTITUTION_ID = "unsw";
	private static final Duration PROCESSING_LEASE = Duration.ofSeconds(30);

	private final Clock clock;
	private final VcRequestStore requests;

	public SimulatedVcPlatformClient(Clock clock, VcRequestStore requests) {
		this.clock = clock;
		this.requests = requests;
	}

	@Override
	public PresentationRequest startPresentation(PresentationProfile profile, String purpose) {
		Objects.requireNonNull(profile, "profile");
		String requestId = UUID.randomUUID().toString();
		Instant startedAt = clock.instant();
		Instant expiresAt = startedAt.plus(REQUEST_LIFETIME);
		requests.create(requestId, new VcRequestStore.Request(profile, startedAt, expiresAt, true, null, null, null, null));
		return new PresentationRequest(
				requestId, profile, URI.create("unswsoc-simulated-wallet:" + requestId), expiresAt, true);
	}

	public void present(String requestId, SimulatedOutcome outcome, String studentId) {
		requests.answer(requestId, Objects.requireNonNull(outcome, "outcome"), studentId, clock.instant());
	}

	@Override
	public PresentationResult fetchResult(String requestId) {
		VcRequestStore.Claim claim = requests.claim(requestId, clock.instant(), PROCESSING_LEASE);
		if (claim.state() != VcRequestStore.State.CLAIMED) {
			return CredWorksVcPlatformClient.unavailable(claim.state(), true);
		}
		VcRequestStore.Request request = claim.request();
		if (request.outcome() == null) {
			return requests.release(requestId, claim.owner(), clock.instant())
					? PresentationResult.pending(true)
					: CredWorksVcPlatformClient.unavailable(VcRequestStore.State.UNCERTAIN, true);
		}
		PresentationResult result;
		if (request.outcome() == SimulatedOutcome.VALID) {
			String disclosedId = request.profile().disclosesStudentId() ? request.studentId() : null;
			result = PresentationResult.valid(new VerifiedClaims(INSTITUTION_ID, disclosedId), true);
		} else {
			String code = request.outcome().refusalCode();
			result = PresentationResult.refused(RefusalCodes.statusFor(code), code, true);
		}
		if (request.outcome() == SimulatedOutcome.SERVICE_OUTAGE) {
			return requests.release(requestId, claim.owner(), clock.instant())
					? result : CredWorksVcPlatformClient.unavailable(VcRequestStore.State.UNCERTAIN, true);
		}
		return requests.complete(requestId, claim.owner(), clock.instant())
				? result : CredWorksVcPlatformClient.unavailable(VcRequestStore.State.UNCERTAIN, true);
	}
}
