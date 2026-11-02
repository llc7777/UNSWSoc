package com.unswsoc.backend.vc;

/**
 * What the simulated wallet answers with. Refusals carry the same codes CredWorks uses, so the
 * simulated and real clients share one mapping (RefusalCodes) and behave alike.
 */
public enum SimulatedOutcome {
	VALID(null),
	// Examples of each failed check: CredWorks uses these codes for more than expiry and revocation
	EXPIRED("FRESHNESS_CHECK_FAILED"),
	REVOKED("STATUS_CHECK_FAILED"),
	TAMPERED("INVALID_SIGNATURE"),
	NOT_ENROLLED("ENROLMENT_REQUIRED"),
	UNTRUSTED_ISSUER("ISSUER_NOT_AUTHORIZED"),
	TIMED_OUT("SESSION_EXPIRED"),
	SERVICE_OUTAGE("RUNTIME_UNAVAILABLE");

	private final String refusalCode;

	SimulatedOutcome(String refusalCode) {
		this.refusalCode = refusalCode;
	}

	String refusalCode() {
		return refusalCode;
	}
}
