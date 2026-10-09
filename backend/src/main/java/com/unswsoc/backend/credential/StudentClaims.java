package com.unswsoc.backend.credential;

/** Shape depends on the EDU_VC schema from H18CBANANA-3. */
public record StudentClaims(String studentId, String fullName) {

	/** Records print every field by default; redact so a stray log call can't leak claim values. */
	@Override
	public String toString() {
		return "StudentClaims[redacted]";
	}
}
