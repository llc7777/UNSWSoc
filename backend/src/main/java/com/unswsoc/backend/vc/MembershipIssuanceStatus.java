package com.unswsoc.backend.vc;

/** Issuance progress only. Membership expiry and revocation are separate lifecycle decisions. */
public enum MembershipIssuanceStatus {
	PENDING,
	ISSUED,
	FAILED,
	EXPIRED
}
