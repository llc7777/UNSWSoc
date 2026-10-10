package com.unswsoc.backend.vc;

import static java.util.Map.entry;

import java.util.Map;

/**
 * Maps CredWorks' stable refusal codes to a PresentationStatus. Any code not listed here
 * (including INVALID_SIGNATURE, BINDING_CHECK_FAILED, MISSING_DISCLOSURE, RESULT_CONSUMED and
 * codes added later) is INVALID, so an unknown refusal can never grant access.
 *
 * <p>FRESHNESS_CHECK_FAILED as expired and STATUS_CHECK_FAILED as revoked are inferred from the
 * public CredWorks docs (credential exp and status-list checks); confirm them with CredWorks.
 */
final class RefusalCodes {

	private static final Map<String, PresentationStatus> STATUS_BY_CODE = Map.ofEntries(
			entry("FRESHNESS_CHECK_FAILED", PresentationStatus.EXPIRED),
			entry("STATUS_CHECK_FAILED", PresentationStatus.REVOKED),
			entry("ISSUER_NOT_AUTHORIZED", PresentationStatus.UNTRUSTED_ISSUER),
			entry("SESSION_EXPIRED", PresentationStatus.TIMED_OUT),
			// Problems on our side or EDU_VC's, not with the student's credential.
			entry("RUNTIME_UNAVAILABLE", PresentationStatus.FAILED),
			entry("REQUEST_DEADLINE", PresentationStatus.FAILED),
			entry("REQUEST_TOO_LARGE", PresentationStatus.FAILED),
			entry("SESSION_BAD_REQUEST", PresentationStatus.FAILED),
			entry("SESSION_ACCESS_DENIED", PresentationStatus.FAILED),
			entry("SESSION_CAPACITY", PresentationStatus.FAILED),
			entry("SCOPE_NOT_PERMITTED", PresentationStatus.FAILED),
			entry("EVIDENCE_UNAVAILABLE", PresentationStatus.FAILED),
			entry("EVIDENCE_STALE", PresentationStatus.FAILED),
			entry("EVIDENCE_REFRESH_FAILED", PresentationStatus.FAILED),
			entry("PERMISSION_VERSION_UNSUPPORTED", PresentationStatus.FAILED));

	private RefusalCodes() {}

	static PresentationStatus statusFor(String code) {
		// Map.ofEntries rejects null lookups, and a refusal without a code is still a refusal.
		return code == null ? PresentationStatus.INVALID : STATUS_BY_CODE.getOrDefault(code, PresentationStatus.INVALID);
	}
}
