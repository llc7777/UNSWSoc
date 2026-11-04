package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.AssignExecutiveRequest;
import com.unswsoc.backend.dto.SocietyExecutiveResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.exception.ExecutiveNotFoundException;
import com.unswsoc.backend.exception.ExecutiveRoleConflictException;
import com.unswsoc.backend.exception.MembershipNotFoundException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.NotSocietyPresidentException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** A society's president assigns and removes its executive roles, including at handover (H18CBANANA-31). */
@Service
public class ExecutiveService {

	static final String PRESIDENT = "President";

	private final SocietyRepository societies;
	private final RoleAssignmentRepository assignments;
	private final RoleRepository roles;
	private final MembershipRepository memberships;
	private final Clock clock;

	public ExecutiveService(SocietyRepository societies, RoleAssignmentRepository assignments, RoleRepository roles,
			MembershipRepository memberships, Clock clock) {
		this.societies = societies;
		this.assignments = assignments;
		this.roles = roles;
		this.memberships = memberships;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public List<SocietyExecutiveResponse> list(UUID userId, UUID societyId) {
		if (!societies.existsById(societyId)) {
			throw new SocietyNotFoundException(societyId);
		}
		if (!assignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)) {
			throw new NotSocietyExecutiveException();
		}
		// Mapped here, inside the transaction: open-in-view is off, so each user can't be loaded after it closes
		return assignments.findAllBySocietyIdAndRoleNameOrderByTitleAsc(societyId, RoleName.EXECUTIVE).stream()
				.map(assignment -> SocietyExecutiveResponse.from(assignment, userId))
				.toList();
	}

	@Transactional
	public SocietyExecutiveResponse assign(UUID presidentId, UUID societyId, AssignExecutiveRequest body) {
		Society society = lockedSociety(societyId);
		requirePresident(presidentId, societyId);
		Membership membership = memberships.findById(body.membershipId())
				.filter(m -> m.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new MembershipNotFoundException(body.membershipId()));
		if (!isCurrent(membership, clock.instant())) {
			throw new ExecutiveRoleConflictException("Only current members can be executives");
		}
		UUID userId = membership.getUser().getId();
		if (assignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)) {
			throw new ExecutiveRoleConflictException("This member is already an executive");
		}
		RoleAssignment saved = assignments.save(new RoleAssignment(membership.getUser(),
				roles.getReferenceById(RoleName.EXECUTIVE), society, body.title().trim()));
		return SocietyExecutiveResponse.from(saved, presidentId);
	}

	/** Stored ACTIVE isn't enough until the expiry job runs: the term must have started and not yet ended. */
	static boolean isCurrent(Membership membership, Instant now) {
		return membership.statusAt(now) == MembershipStatus.ACTIVE && !membership.getJoinedAt().isAfter(now);
	}

	/** Removes an executive role straight away; the last president stays until another one is assigned. */
	@Transactional
	public void remove(UUID presidentId, UUID societyId, UUID assignmentId) {
		lockedSociety(societyId);
		requirePresident(presidentId, societyId);
		RoleAssignment assignment = assignments.findByIdAndSocietyIdAndRoleName(assignmentId, societyId,
				RoleName.EXECUTIVE).orElseThrow(() -> new ExecutiveNotFoundException(assignmentId));
		if (isPresident(assignment)
				&& assignments.countBySocietyIdAndRoleNameAndTitleIgnoreCase(societyId, RoleName.EXECUTIVE,
						PRESIDENT) == 1) {
			throw new ExecutiveRoleConflictException("Assign another president before removing the last one");
		}
		assignments.delete(assignment);
	}

	// Every executive change locks the society first, so two presidents can't remove each other at once
	private Society lockedSociety(UUID societyId) {
		return societies.findLockedById(societyId).orElseThrow(() -> new SocietyNotFoundException(societyId));
	}

	private void requirePresident(UUID userId, UUID societyId) {
		boolean president = assignments.findByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)
				.filter(ExecutiveService::isPresident)
				.isPresent();
		if (!president) {
			throw new NotSocietyPresidentException();
		}
	}

	private static boolean isPresident(RoleAssignment assignment) {
		return PRESIDENT.equalsIgnoreCase(assignment.getTitle());
	}
}
