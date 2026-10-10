package com.unswsoc.backend.vc;

/**
 * Claims EDU_VC verified for a currently enrolled student (an unenrolled student is refused, never
 * returned as VALID). studentId is null unless the profile discloses it.
 */
public record VerifiedClaims(String institutionId, String studentId) {

	/** Records print every field by default; redact so a stray log call cannot leak claim values. */
	@Override
	public String toString() {
		return "VerifiedClaims[redacted]";
	}
}
