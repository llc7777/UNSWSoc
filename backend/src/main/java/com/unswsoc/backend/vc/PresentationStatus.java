package com.unswsoc.backend.vc;

public enum PresentationStatus {
	/** The wallet has not responded yet; poll again. */
	PENDING,
	VALID,
	EXPIRED,
	REVOKED,
	/** Tampered, wrongly bound, missing a disclosure, replayed or otherwise unverifiable. */
	INVALID,
	UNTRUSTED_ISSUER,
	/** The request ran out of time before the wallet responded. */
	TIMED_OUT,
	/** EDU_VC was unreachable or returned an error. Never treated as success. */
	FAILED;

	public boolean isFinal() {
		return this != PENDING;
	}
}
