package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.temporal.TemporalAdjusters;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.exception.ApplicationAlreadyDecidedException;
import com.unswsoc.backend.exception.ApplicationNotFoundException;
import com.unswsoc.backend.exception.CannotRevokeOwnMembershipException;
import com.unswsoc.backend.exception.LastPresidentException;
import com.unswsoc.backend.exception.MembershipAlreadyRevokedException;
import com.unswsoc.backend.exception.MembershipNotFoundException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.MembershipApplicationRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Lets a society's executives see and decide its pending membership applications (H18CBANANA-11). */
@Service
public class MembershipReviewService {

	private static final Logger log = LoggerFactory.getLogger(MembershipReviewService.class);

	/** Memberships run to the end of the calendar year they start in, like a society's annual term. */
	static final ZoneId SYDNEY = ZoneId.of("Australia/Sydney");

	private final MembershipApplicationRepository applications;
	private final MembershipRepository memberships;
	private final RoleAssignmentRepository roleAssignments;
	private final SocietyRepository societies;
	private final UserRepository users;
	private final MembershipIssuanceJobRepository issuanceJobs;
	private final MembershipHistory history;
	private final AccessPolicy access;
	private final Clock clock;

	public MembershipReviewService(MembershipApplicationRepository applications, MembershipRepository memberships,
			RoleAssignmentRepository roleAssignments, SocietyRepository societies, UserRepository users,
			MembershipIssuanceJobRepository issuanceJobs, MembershipHistory history, AccessPolicy access, Clock clock) {
		this.applications = applications;
		this.memberships = memberships;
		this.roleAssignments = roleAssignments;
		this.societies = societies;
		this.users = users;
		this.issuanceJobs = issuanceJobs;
		this.history = history;
		this.access = access;
		this.clock = clock;
	}

	/** The societies the user is an executive of, by name, with how many applications are waiting. */
	@Transactional(readOnly = true)
	public List<ExecutiveSocietyResponse> executiveSocieties(UUID userId) {
		return roleAssignments.findAllByUserId(userId).stream()
				.filter(assignment -> assignment.getRole().getName() == RoleName.EXECUTIVE)
				.map(RoleAssignment::getSociety)
				.map(society -> new ExecutiveSocietyResponse(society.getId(), society.getName(),
						applications.countBySocietyIdAndStatus(society.getId(), ApplicationStatus.PENDING),
						society.getStatus(), society.getSuspensionReason()))
				.sorted(Comparator.comparing(ExecutiveSocietyResponse::name))
				.toList();
	}

	/** The society's members, newest first. */
	@Transactional(readOnly = true)
	public List<Membership> members(UUID executiveId, UUID societyId) {
		requireExecutive(executiveId, societyId);
		return memberships.findAllBySocietyIdOrderByJoinedAtDesc(societyId);
	}

	/** Pending applications for the society, oldest first. */
	@Transactional(readOnly = true)
	public List<MembershipApplication> pendingApplications(UUID executiveId, UUID societyId) {
		requireExecutive(executiveId, societyId);
		return applications.findAllBySocietyIdAndStatusOrderByAppliedAtAsc(societyId, ApplicationStatus.PENDING);
	}

	/** Approves the application and gives the applicant an active membership until the end of the year. */
	@Transactional
	public Membership approve(UUID executiveId, UUID societyId, UUID applicationId) {
		// Same lock as revoke(), so an approval never renews a membership from a state a revoke is changing
		lockSocietyAsExecutive(executiveId, societyId);
		MembershipApplication application = pendingApplication(executiveId, societyId, applicationId);
		Instant now = clock.instant();
		application.approve(users.getReferenceById(executiveId), now);

		Instant expiresAt = endOfYear(now);
		Membership membership = memberships.findByUserIdAndSocietyId(application.getApplicant().getId(), societyId)
				.map(returning -> {
					returning.renew(now, expiresAt);
					return returning;
				})
				.orElseGet(() -> memberships.save(new Membership(
						application.getApplicant(), application.getSociety(), MembershipStatus.ACTIVE, now, expiresAt)));
		history.joined(membership);
		// Commit the intent with approval. No remote issuer call can roll back the membership.
		issuanceJobs.save(new MembershipIssuanceJob(application, membership, now));
		return membership;
	}

	/**
	 * Revokes a member's membership, with a reason for the executives. The credential is not usable afterwards:
	 * every later eligibility check sees a membership that is not active (see MembershipIssuanceEligibilityService).
	 * The row records who and when, and the reason is kept out of the log line because it is free text.
	 */
	@Transactional
	public Membership revoke(UUID executiveId, UUID societyId, UUID membershipId, String reason) {
		lockSocietyAsExecutive(executiveId, societyId);
		Membership membership = memberships.findForUpdate(membershipId, societyId)
				.orElseThrow(() -> new MembershipNotFoundException(membershipId));
		// Revoking also ends the member's executive role, so refusing self-revocation means whoever revokes is
		// still an executive afterwards and a society can never be left without one this way.
		if (membership.getUser().getId().equals(executiveId)) {
			throw new CannotRevokeOwnMembershipException();
		}
		if (membership.getStatus() == MembershipStatus.REVOKED) {
			throw new MembershipAlreadyRevokedException(membershipId);
		}
		RoleAssignment executiveRole = roleAssignments.findByUserIdAndRoleNameAndSocietyId(
				membership.getUser().getId(), RoleName.EXECUTIVE, societyId).orElse(null);
		// Same rule as removing an executive: the last president stays until another one is assigned
		if (executiveRole != null && roleAssignments.isOnlyPresident(executiveRole)) {
			throw new LastPresidentException();
		}
		membership.revoke(users.getReferenceById(executiveId), reason, clock.instant());
		history.revoked(membership);
		// Losing membership also ends any executive role in this society, in the same transaction, so a revoked
		// member cannot keep managing it.
		if (executiveRole != null) {
			roleAssignments.delete(executiveRole);
		}
		log.info("event=membership_revoked membershipId={} societyId={} revokedBy={} requestId={}",
				membershipId, societyId, executiveId, RequestIdFilter.current());
		return membership;
	}

	@Transactional
	public void reject(UUID executiveId, UUID societyId, UUID applicationId) {
		pendingApplication(executiveId, societyId, applicationId)
				.reject(users.getReferenceById(executiveId), clock.instant());
	}

	private MembershipApplication pendingApplication(UUID executiveId, UUID societyId, UUID applicationId) {
		requireExecutive(executiveId, societyId);
		MembershipApplication application = applications.findByIdAndSocietyId(applicationId, societyId)
				.orElseThrow(() -> new ApplicationNotFoundException(applicationId));
		if (application.getStatus() != ApplicationStatus.PENDING) {
			throw new ApplicationAlreadyDecidedException(applicationId, application.getStatus());
		}
		return application;
	}

	/** 31 December, 23:59:59 Sydney time, of the year containing now. */
	static Instant endOfYear(Instant now) {
		return now.atZone(SYDNEY)
				.with(TemporalAdjusters.lastDayOfYear())
				.with(LocalTime.of(23, 59, 59))
				.toInstant();
	}

	/**
	 * Locks the society row, as executive changes do, so two executives acting on different membership rows (two
	 * presidents revoking each other, an approval racing a revoke) are serialised. Authorises before locking so
	 * a signed-in non-executive cannot hold the lock, and again after it, because the executive's own role may
	 * have been removed while waiting.
	 */
	private void lockSocietyAsExecutive(UUID executiveId, UUID societyId) {
		requireExecutive(executiveId, societyId);
		societies.findLockedById(societyId).orElseThrow(() -> new SocietyNotFoundException(societyId));
		requireExecutive(executiveId, societyId);
	}

	private void requireExecutive(UUID userId, UUID societyId) {
		if (!access.isExecutiveOf(userId, societyId)) {
			throw new AccessDeniedException("Only this society's executives can see its members and applications");
		}
	}
}
