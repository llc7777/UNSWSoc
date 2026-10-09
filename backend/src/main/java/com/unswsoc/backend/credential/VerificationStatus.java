package com.unswsoc.backend.credential;

public enum VerificationStatus {
	VALID,
	EXPIRED,
	REVOKED,
	INVALID,
	UNTRUSTED_ISSUER,
	/** Set by AuthService when the verifier throws or returns nothing; never returned by the verifier. */
	UNVERIFIABLE
}
