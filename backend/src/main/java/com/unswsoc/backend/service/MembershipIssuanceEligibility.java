package com.unswsoc.backend.service;

/** Eligibility at one instant, not holder authorization or a reservation to issue later. */
public enum MembershipIssuanceEligibility {

	ELIGIBLE,
	JOB_NOT_FOUND,
	JOB_NOT_WAITING,
	APPLICATION_NOT_APPROVED,
	MEMBERSHIP_MISMATCH,
	MEMBERSHIP_NOT_ACTIVE,
	MEMBERSHIP_TERM_CHANGED,
	MEMBERSHIP_NOT_STARTED,
	MEMBERSHIP_EXPIRED,
	ACCOUNT_NOT_ACTIVE,
	SOCIETY_NOT_APPROVED;

	public boolean isEligible() {
		return this == ELIGIBLE;
	}
}
