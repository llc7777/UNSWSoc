package com.unswsoc.backend.vc;

/** Claims EDU_VC verified. studentId is null unless the profile discloses it. */
public record VerifiedClaims(boolean enrolled, String institutionId, String studentId) {

	/** Records print every field by default; redact so a stray log call cannot leak claim values. */
	@Override
	public String toString() {
		return "VerifiedClaims[redacted]";
	}
}
