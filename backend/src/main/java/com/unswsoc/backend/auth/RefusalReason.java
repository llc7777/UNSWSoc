package com.unswsoc.backend.auth;

import com.unswsoc.backend.credential.VerificationStatus;

/** Codes are the contract with the frontend's message map. */
public enum RefusalReason {
	EXPIRED("CREDENTIAL_EXPIRED", "Credential has expired"),
	REVOKED("CREDENTIAL_REVOKED", "Credential has been revoked"),
	INVALID("CREDENTIAL_INVALID", "Credential could not be verified"),
	UNTRUSTED_ISSUER("ISSUER_UNTRUSTED", "Credential could not be verified"),
	UNVERIFIABLE("CREDENTIAL_UNVERIFIABLE", "Credential could not be verified. Please try again.");

	private final String code;
	private final String message;

	RefusalReason(String code, String message) {
		this.code = code;
		this.message = message;
	}

	public String code() { return code; }
	public String message() { return message; }

	public static RefusalReason from(VerificationStatus status) {
		return switch (status) {
			case EXPIRED -> EXPIRED;
			case REVOKED -> REVOKED;
			case INVALID -> INVALID;
			case UNTRUSTED_ISSUER -> UNTRUSTED_ISSUER;
			case UNVERIFIABLE -> UNVERIFIABLE;
			case VALID -> throw new IllegalArgumentException("VALID is not a refusal");
		};
	}
}
