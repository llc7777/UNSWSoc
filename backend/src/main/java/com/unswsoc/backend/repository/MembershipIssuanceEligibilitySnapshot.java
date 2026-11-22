package com.unswsoc.backend.repository;

import java.time.Instant;

import com.unswsoc.backend.entity.MembershipIssuanceJobStatus;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.UserStatus;

/** Scalar query result: reads current database state without reusing cached JPA entities. */
public record MembershipIssuanceEligibilitySnapshot(
		MembershipIssuanceJobStatus jobStatus,
		boolean approvalValid,
		boolean matchingMembership,
		MembershipStatus membershipStatus,
		UserStatus userStatus,
		SocietyStatus societyStatus,
		Instant approvedFrom,
		Instant approvedUntil,
		Instant membershipFrom,
		Instant membershipUntil) {

	@Override
	public String toString() {
		return "MembershipIssuanceEligibilitySnapshot[redacted]";
	}
}
