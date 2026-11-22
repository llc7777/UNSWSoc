package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RoleAssignmentRepository extends JpaRepository<RoleAssignment, UUID> {

	Optional<RoleAssignment> findByUserIdAndRoleNameAndSocietyId(UUID userId, RoleName roleName, UUID societyId);

	Optional<RoleAssignment> findByUserIdAndRoleNameAndSocietyIsNull(UUID userId, RoleName roleName);

	boolean existsByUserIdAndRoleNameAndSocietyId(UUID userId, RoleName roleName, UUID societyId);

	boolean existsByUserIdAndRoleNameAndSocietyIsNull(UUID userId, RoleName roleName);

	List<RoleAssignment> findAllByUserId(UUID userId);

	List<RoleAssignment> findAllBySocietyIdAndRoleNameOrderByTitleAsc(UUID societyId, RoleName roleName);

	Optional<RoleAssignment> findByIdAndSocietyIdAndRoleName(UUID id, UUID societyId, RoleName roleName);

	long countBySocietyIdAndRoleNameAndTitleIgnoreCase(UUID societyId, RoleName roleName, String title);

	/** Whether this is its society's only President, who must stay until another one is assigned. */
	default boolean isOnlyPresident(RoleAssignment assignment) {
		return assignment.isPresident() && assignment.getSociety() != null
				&& countBySocietyIdAndRoleNameAndTitleIgnoreCase(assignment.getSociety().getId(), RoleName.EXECUTIVE,
						RoleAssignment.PRESIDENT_TITLE) == 1;
	}
}
