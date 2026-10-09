package com.unswsoc.backend.credential;

/** Claims may be present even on a refusal (e.g. an expired but well-formed credential). */
public record VerificationOutcome(VerificationStatus status, StudentClaims claims) {

	public boolean isValid() {
		return status == VerificationStatus.VALID;
	}
}
