package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateSocietyRequest;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.DuplicateSocietyException;
import com.unswsoc.backend.exception.SocietyAlreadyReviewedException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class SocietyService {

	private final SocietyRepository societies;
	private final UserRepository users;
	private final RoleAssignmentRepository roleAssignments;
	private final RoleRepository roles;
	private final MembershipRepository memberships;
	private final MembershipIssuanceJobRepository issuanceJobs;
	private final MembershipHistory history;
	private final Clock clock;

	public SocietyService(SocietyRepository societies, UserRepository users,
			RoleAssignmentRepository roleAssignments, RoleRepository roles, MembershipRepository memberships,
			MembershipIssuanceJobRepository issuanceJobs, MembershipHistory history, Clock clock) {
		this.societies = societies;
		this.users = users;
		this.roleAssignments = roleAssignments;
		this.roles = roles;
		this.memberships = memberships;
		this.issuanceJobs = issuanceJobs;
		this.history = history;
		this.clock = clock;
	}

	@Transactional
	public Society request(UUID userId, CreateSocietyRequest body) {
		User requester = users.findById(userId)
				.orElseThrow(() -> new AccessDeniedException("Unknown user"));
		String name = body.name().trim();
		String slug = slugOf(name);
		if (societies.existsByNameIgnoreCase(name) || societies.existsBySlug(slug)) {
			throw new DuplicateSocietyException(name);
		}
		return societies.save(new Society(slug, name, body.description().trim(), requester));
	}

	@Transactional(readOnly = true)
	public List<Society> requestsBy(UUID userId) {
		return societies.findAllByRequestedByIdOrderByCreatedAtDesc(userId);
	}

	@Transactional(readOnly = true)
	public List<Society> pending(UUID adminId) {
		requireAdmin(adminId);
		return societies.findAllByStatusOrderByCreatedAtAsc(SocietyStatus.PENDING);
	}

	/** Approves the request and makes the requester its first President and an active member, all at once. */
	@Transactional
	public Society approve(UUID adminId, UUID societyId) {
		User admin = requireAdmin(adminId);
		Society society = pendingSociety(societyId);
		society.approve(admin);
		if (society.getRequestedBy() != null) {
			makeFirstPresident(society, society.getRequestedBy());
		}
		return society;
	}

	@Transactional
	public Society reject(UUID adminId, UUID societyId, String reason) {
		User admin = requireAdmin(adminId);
		Society society = pendingSociety(societyId);
		society.reject(admin, reason.trim());
		return society;
	}

	private User requireAdmin(UUID userId) {
		if (!roleAssignments.existsByUserIdAndRoleNameAndSocietyIsNull(userId, RoleName.ADMIN)) {
			throw new AccessDeniedException("Only admins can review society requests");
		}
		return users.findById(userId).orElseThrow(() -> new AccessDeniedException("Unknown user"));
	}

	private void makeFirstPresident(Society society, User requester) {
		Instant now = clock.instant();
		Instant expiresAt = MembershipReviewService.endOfYear(now);
		Membership membership = memberships.findByUserIdAndSocietyId(requester.getId(), society.getId())
				.map(existing -> {
					existing.renew(now, expiresAt);
					return existing;
				})
				.orElseGet(() -> memberships.save(new Membership(requester, society, MembershipStatus.ACTIVE, now, expiresAt)));
		history.joined(membership);
		issuanceJobs.save(MembershipIssuanceJob.forSocietyApproval(society, membership, now));
		if (!roleAssignments.existsByUserIdAndRoleNameAndSocietyId(requester.getId(), RoleName.EXECUTIVE,
				society.getId())) {
			roleAssignments.save(new RoleAssignment(requester, roles.getReferenceById(RoleName.EXECUTIVE), society,
					RoleAssignment.PRESIDENT_TITLE));
		}
	}

	// Locked so two admins deciding the same request at once are decided one at a time (review #9)
	private Society pendingSociety(UUID societyId) {
		Society society = societies.findLockedById(societyId)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		if (society.getStatus() != SocietyStatus.PENDING) {
			throw new SocietyAlreadyReviewedException(societyId, society.getStatus());
		}
		return society;
	}

	static String slugOf(String name) {
		return name.toLowerCase(Locale.ROOT)
				.replaceAll("[^a-z0-9]+", "-")
				.replaceAll("(^-+|-+$)", "");
	}
}
