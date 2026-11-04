package com.unswsoc.backend.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.exception.SocietyStatusConflictException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Admins suspend a society that breaks the rules and reactivate it later. Suspension only changes
 * the society; its memberships and executives stay as they are.
 */
@Service
public class SocietySuspensionService {

	private final SocietyRepository societies;
	private final RoleAssignmentRepository roleAssignments;
	private final Clock clock;

	public SocietySuspensionService(SocietyRepository societies, RoleAssignmentRepository roleAssignments,
			Clock clock) {
		this.societies = societies;
		this.roleAssignments = roleAssignments;
		this.clock = clock;
	}

	/** Societies an admin can suspend or reactivate: approved and suspended ones, by name. */
	@Transactional(readOnly = true)
	public List<Society> manageable(UUID adminId) {
		requireAdmin(adminId);
		return societies.findAllByStatusInOrderByNameAsc(List.of(SocietyStatus.APPROVED, SocietyStatus.SUSPENDED));
	}

	@Transactional
	public Society suspend(UUID adminId, UUID societyId, String reason) {
		requireAdmin(adminId);
		Society society = lockedSociety(societyId);
		if (society.getStatus() != SocietyStatus.APPROVED) {
			throw new SocietyStatusConflictException("Only an approved society can be suspended");
		}
		society.suspend(reason.trim(), clock.instant());
		return society;
	}

	@Transactional
	public Society reactivate(UUID adminId, UUID societyId) {
		requireAdmin(adminId);
		Society society = lockedSociety(societyId);
		if (society.getStatus() != SocietyStatus.SUSPENDED) {
			throw new SocietyStatusConflictException("Only a suspended society can be reactivated");
		}
		society.reactivate();
		return society;
	}

	// Locked so two admins acting on the same society at once are handled one at a time
	private Society lockedSociety(UUID societyId) {
		return societies.findLockedById(societyId).orElseThrow(() -> new SocietyNotFoundException(societyId));
	}

	private void requireAdmin(UUID userId) {
		if (!roleAssignments.existsByUserIdAndRoleNameAndSocietyIsNull(userId, RoleName.ADMIN)) {
			throw new AccessDeniedException("Only admins can suspend or reactivate societies");
		}
	}
}
