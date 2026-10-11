package com.unswsoc.backend.membership;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lets a society's executives see and decide its pending membership applications (H18CBANANA-11). */
@Service
public class MembershipReviewService {

	static final Duration MEMBERSHIP_TERM = Duration.ofDays(365);

	private final MembershipApplicationRepository applications;
	private final MembershipRepository memberships;
	private final Clock clock;

	public MembershipReviewService(
			MembershipApplicationRepository applications, MembershipRepository memberships, Clock clock) {
		this.applications = applications;
		this.memberships = memberships;
		this.clock = clock;
	}

	/** Pending applications for the society, oldest first. */
	@Transactional(readOnly = true)
	public List<MembershipApplication> pendingApplications(Long executiveId, Long societyId) {
		requireExecutive(executiveId, societyId, clock.instant());
		return applications.findBySocietyIdAndStatusOrderByAppliedAtAsc(societyId, ApplicationStatus.PENDING);
	}

	/** Approves the application and gives the applicant an active membership for one term. */
	@Transactional
	public Membership approve(Long executiveId, Long societyId, Long applicationId) {
		Instant now = clock.instant();
		MembershipApplication application = pendingApplication(executiveId, societyId, applicationId, now);
		application.decide(ApplicationStatus.APPROVED, executiveId, now);

		Instant expiresAt = now.plus(MEMBERSHIP_TERM);
		return memberships.findBySocietyIdAndUserId(societyId, application.getApplicantId())
				.map(returning -> {
					returning.rejoin(now, expiresAt);
					return returning;
				})
				.orElseGet(() -> memberships.save(new Membership(
						societyId, application.getApplicantId(), MembershipRole.MEMBER, now, expiresAt)));
	}

	@Transactional
	public void reject(Long executiveId, Long societyId, Long applicationId) {
		Instant now = clock.instant();
		pendingApplication(executiveId, societyId, applicationId, now)
				.decide(ApplicationStatus.REJECTED, executiveId, now);
	}

	private MembershipApplication pendingApplication(
			Long executiveId, Long societyId, Long applicationId, Instant now) {
		requireExecutive(executiveId, societyId, now);
		MembershipApplication application = applications.findByIdAndSocietyId(applicationId, societyId)
				.orElseThrow(() -> new ApplicationNotFoundException(applicationId));
		if (application.getStatus() != ApplicationStatus.PENDING) {
			throw new ApplicationAlreadyDecidedException(applicationId, application.getStatus());
		}
		return application;
	}

	private void requireExecutive(Long userId, Long societyId, Instant now) {
		if (!memberships.existsBySocietyIdAndUserIdAndRoleAndExpiresAtAfter(
				societyId, userId, MembershipRole.EXECUTIVE, now)) {
			throw new AccessDeniedException("Only this society's executives can review its applications");
		}
	}
}
