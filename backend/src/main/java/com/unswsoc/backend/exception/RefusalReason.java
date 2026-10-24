package com.unswsoc.backend.exception;

import com.unswsoc.backend.vc.PresentationStatus;
import com.unswsoc.backend.vc.StudentId;

/** Codes are the contract with the frontend's message map. */
public enum RefusalReason {
	EXPIRED("CREDENTIAL_EXPIRED", "Credential has expired"),
	REVOKED("CREDENTIAL_REVOKED", "Credential has been revoked"),
	INVALID("CREDENTIAL_INVALID", "Credential could not be verified"),
	UNTRUSTED_ISSUER("ISSUER_UNTRUSTED", "Credential could not be verified"),
	STUDENT_ID_MISSING("STUDENT_ID_MISSING",
			"Your credential did not include a student number, so we cannot sign you in."),
	STUDENT_ID_TOO_LONG("STUDENT_ID_TOO_LONG",
			"The student number in your credential is too long to be a zID."),
	STUDENT_ID_INVALID("STUDENT_ID_INVALID",
			"The student number in your credential is not a valid zID (a z followed by 7 digits)."),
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

	public static RefusalReason from(StudentId.Problem problem) {
		return switch (problem) {
			case MISSING -> STUDENT_ID_MISSING;
			case TOO_LONG -> STUDENT_ID_TOO_LONG;
			case INVALID_FORMAT -> STUDENT_ID_INVALID;
		};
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
