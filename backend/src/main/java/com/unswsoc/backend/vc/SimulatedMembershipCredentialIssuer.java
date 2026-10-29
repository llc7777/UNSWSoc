package com.unswsoc.backend.vc;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.NoSuchElementException;
import java.util.Objects;
import java.util.UUID;

/** Test-mode issuance with explicit wallet completion, repeatable polling and atomic retries. */
public class SimulatedMembershipCredentialIssuer implements MembershipCredentialIssuer {

	private static final Duration MAX_OFFER_LIFETIME = Duration.ofMinutes(10);
	private final Clock clock;
	private final int capacity;
	private final Map<UUID, Operation> operations = new HashMap<>();
	private final Map<String, UUID> issuanceIds = new HashMap<>();
	private boolean available = true;

	public SimulatedMembershipCredentialIssuer(Clock clock) {
		this(clock, 1000);
	}

	SimulatedMembershipCredentialIssuer(Clock clock, int capacity) {
		this.clock = Objects.requireNonNull(clock, "clock");
		if (capacity < 1) {
			throw new IllegalArgumentException("capacity must be positive");
		}
		this.capacity = capacity;
	}

	@Override
	public synchronized MembershipCredentialOffer startIssuance(MembershipIssuanceRequest request) {
		Objects.requireNonNull(request, "request");
		requireAvailable();
		Operation existing = operations.get(request.operationId());
		if (existing != null) {
			if (!existing.request().equals(request)) {
				throw new IllegalArgumentException("An operation ID cannot be reused with different issuance input");
			}
			return existing.offer();
		}
		Instant now = clock.instant();
		if (request.validFrom().isAfter(now) || !now.isBefore(request.offerExpiresAt())
				|| request.offerExpiresAt().isAfter(now.plus(MAX_OFFER_LIFETIME))) {
			throw new IllegalArgumentException("Offer must be live for at most ten minutes and credential validity must have begun");
		}
		if (operations.size() >= capacity) {
			throw new VcPlatformException("Simulated issuance capacity reached");
		}
		String issuanceId = UUID.randomUUID().toString();
		MembershipCredentialOffer offer = new MembershipCredentialOffer(issuanceId,
				URI.create("unswsoc-simulated-issuance:" + issuanceId), request.offerExpiresAt(), true);
		operations.put(request.operationId(), new Operation(request, offer,
				new MembershipIssuanceResult(MembershipIssuanceStatus.PENDING, null, null, true)));
		issuanceIds.put(issuanceId, request.operationId());
		return offer;
	}

	@Override
	public synchronized MembershipIssuanceResult fetchIssuanceStatus(String issuanceId) {
		requireAvailable();
		Operation operation = operation(issuanceId);
		return operation == null
				? new MembershipIssuanceResult(MembershipIssuanceStatus.FAILED, null, "ISSUANCE_NOT_FOUND", true)
				: expireIfPending(operation).result();
	}

	/** Test control: simulate successful credential commitment or a terminal issuance failure. */
	public synchronized void completeIssuance(String issuanceId, boolean successful) {
		requireAvailable();
		Operation operation = operation(issuanceId);
		if (operation == null) {
			throw new NoSuchElementException("No simulated issuance with that ID");
		}
		operation = expireIfPending(operation);
		MembershipIssuanceStatus target = successful ? MembershipIssuanceStatus.ISSUED : MembershipIssuanceStatus.FAILED;
		if (operation.result().status() == target) {
			return;
		}
		if (operation.result().status() != MembershipIssuanceStatus.PENDING) {
			throw new IllegalStateException("Simulated issuance is already final");
		}
		MembershipIssuanceResult result = successful
				? new MembershipIssuanceResult(target, URI.create("urn:uuid:" + UUID.randomUUID()), null, true)
				: new MembershipIssuanceResult(target, null, "SIMULATED_ISSUANCE_FAILED", true);
		operations.put(operation.request().operationId(), new Operation(operation.request(), operation.offer(), result));
	}

	/** Test control: an outage throws for starts and polls, never reports successful issuance. */
	public synchronized void setAvailable(boolean available) {
		this.available = available;
	}

	private void requireAvailable() {
		if (!available) {
			throw new VcPlatformException("Simulated issuer is unavailable");
		}
	}

	private Operation operation(String issuanceId) {
		UUID operationId = issuanceIds.get(issuanceId);
		return operationId == null ? null : operations.get(operationId);
	}

	private Operation expireIfPending(Operation operation) {
		if (operation.result().status() == MembershipIssuanceStatus.PENDING
				&& !clock.instant().isBefore(operation.offer().expiresAt())) {
			Operation expired = new Operation(operation.request(), operation.offer(),
					new MembershipIssuanceResult(MembershipIssuanceStatus.EXPIRED, null, "OFFER_EXPIRED", true));
			operations.put(operation.request().operationId(), expired);
			return expired;
		}
		return operation;
	}

	private record Operation(MembershipIssuanceRequest request, MembershipCredentialOffer offer, MembershipIssuanceResult result) {}
}
