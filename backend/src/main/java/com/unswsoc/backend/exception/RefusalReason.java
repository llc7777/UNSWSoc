package com.unswsoc.backend.exception;

import com.unswsoc.backend.vc.PresentationStatus;

/** Codes are the contract with the frontend's message map. */
public enum RefusalReason {
	EXPIRED("CREDENTIAL_EXPIRED", "Credential has expired"),
	REVOKED("CREDENTIAL_REVOKED", "Credential has been revoked"),
	INVALID("CREDENTIAL_INVALID", "Credential could not be verified"),
	UNTRUSTED_ISSUER("ISSUER_UNTRUSTED", "Credential could not be verified"),
	ACCOUNT_SUSPENDED("ACCOUNT_SUSPENDED", "This account has been suspended. Contact an administrator."),
	TIMED_OUT("REQUEST_TIMED_OUT", "Sign-in request expired. Please start again."),
	UNVERIFIABLE("CREDENTIAL_UNVERIFIABLE", "Credentials cannot be verified right now. Please try again.");

	private final String code;
	private final String message;

	RefusalReason(String code, String message) {
		this.code = code;
		this.message = message;
	}

	public String code() {
		return code;
	}

	public String message() {
		return message;
	}

	public static RefusalReason from(PresentationStatus status) {
		return switch (status) {
			case EXPIRED -> EXPIRED;
			case REVOKED -> REVOKED;
			case INVALID -> INVALID;
			case UNTRUSTED_ISSUER -> UNTRUSTED_ISSUER;
			case TIMED_OUT -> TIMED_OUT;
			case FAILED -> UNVERIFIABLE;
			case VALID, PENDING -> throw new IllegalArgumentException(status + " is not a refusal");
		};
	}
}
