package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.MembershipIssuanceJobStatus;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipIssuanceEligibilitySnapshot;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Revalidates queued approval intent using current database values. No issuer call or state change.
 * A future dispatcher must check again at dispatch and coordinate concurrent lifecycle changes;
 * an eligible result must never be cached or treated as a durable authorization.
 */
@Service
public class MembershipIssuanceEligibilityService {

	private final MembershipIssuanceJobRepository jobs;
	private final Clock clock;

	public MembershipIssuanceEligibilityService(MembershipIssuanceJobRepository jobs, Clock clock) {
		this.jobs = jobs;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public MembershipIssuanceEligibility check(UUID jobId) {
		Objects.requireNonNull(jobId, "jobId is required");
		return jobs.findEligibilitySnapshot(jobId)
				.map(snapshot -> evaluate(snapshot, clock.instant()))
				.orElse(MembershipIssuanceEligibility.JOB_NOT_FOUND);
	}

	private static MembershipIssuanceEligibility evaluate(MembershipIssuanceEligibilitySnapshot snapshot, Instant now) {
		if (snapshot.jobStatus() != MembershipIssuanceJobStatus.WAITING_FOR_HOLDER) {
			return MembershipIssuanceEligibility.JOB_NOT_WAITING;
		}
		if (snapshot.applicationStatus() != ApplicationStatus.APPROVED) {
			return MembershipIssuanceEligibility.APPLICATION_NOT_APPROVED;
		}
		if (!snapshot.matchingMembership()) {
			return MembershipIssuanceEligibility.MEMBERSHIP_MISMATCH;
		}
		if (snapshot.membershipStatus() != MembershipStatus.ACTIVE) {
			return MembershipIssuanceEligibility.MEMBERSHIP_NOT_ACTIVE;
		}
		if (!snapshot.approvedFrom().equals(snapshot.membershipFrom())
				|| !snapshot.approvedUntil().equals(snapshot.membershipUntil())) {
			return MembershipIssuanceEligibility.MEMBERSHIP_TERM_CHANGED;
		}
		if (now.isBefore(snapshot.approvedFrom())) {
			return MembershipIssuanceEligibility.MEMBERSHIP_NOT_STARTED;
		}
		if (!now.isBefore(snapshot.approvedUntil())) {
			return MembershipIssuanceEligibility.MEMBERSHIP_EXPIRED;
		}
		if (snapshot.userStatus() != UserStatus.ACTIVE) {
			return MembershipIssuanceEligibility.ACCOUNT_NOT_ACTIVE;
		}
		if (snapshot.societyStatus() != SocietyStatus.APPROVED) {
			return MembershipIssuanceEligibility.SOCIETY_NOT_APPROVED;
		}
		return MembershipIssuanceEligibility.ELIGIBLE;
	}
}
