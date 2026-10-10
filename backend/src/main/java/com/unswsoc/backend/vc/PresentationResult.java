package com.unswsoc.backend.vc;

import java.util.Objects;

/**
 * Outcome of a presentation request. claims are present only when the status is VALID, and
 * reasonCode carries the stable refusal code (for logs and support) on every other final status.
 */
public record PresentationResult(
		PresentationStatus status,
		VerifiedClaims claims,
		String reasonCode,
		boolean simulated) {

	public PresentationResult {
		Objects.requireNonNull(status, "status");
		if ((status == PresentationStatus.VALID) != (claims != null)) {
			throw new IllegalArgumentException("claims must be present exactly when the status is VALID");
		}
	}

	public static PresentationResult valid(VerifiedClaims claims, boolean simulated) {
		return new PresentationResult(PresentationStatus.VALID, Objects.requireNonNull(claims, "claims"), null, simulated);
	}

	public static PresentationResult pending(boolean simulated) {
		return new PresentationResult(PresentationStatus.PENDING, null, null, simulated);
	}

	public static PresentationResult refused(PresentationStatus status, String reasonCode, boolean simulated) {
		return new PresentationResult(status, null, reasonCode, simulated);
	}

	public boolean isValid() {
		return status == PresentationStatus.VALID;
	}
}
