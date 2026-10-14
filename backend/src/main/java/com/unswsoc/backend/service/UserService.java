package com.unswsoc.backend.service;

import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Account creation on first sign-in (H18CBANANA-4). Only ever called after a VALID result. */
@Service
public class UserService {

	private final UserRepository users;
	private final RoleRepository roles;
	private final RoleAssignmentRepository roleAssignments;

	public UserService(UserRepository users, RoleRepository roles, RoleAssignmentRepository roleAssignments) {
		this.users = users;
		this.roles = roles;
		this.roleAssignments = roleAssignments;
	}

	/**
	 * Deliberately not one transaction: when two first sign-ins for the same student race, the loser's
	 * insert fails on a unique key, which would leave a shared transaction unusable. Each repository
	 * call is its own transaction, so the loser can roll back and read the winner's row.
	 */
	public UUID findOrCreate(String studentId) {
		User user = users.findByStudentId(studentId).orElseGet(() -> createOrFetch(studentId));
		ensureStudentRole(user);
		return user.getId();
	}

	/** The roles the user holds right now, or empty if the account no longer exists. */
	@Transactional(readOnly = true)
	public Optional<Set<RoleName>> rolesOf(UUID userId) {
		if (!users.existsById(userId)) {
			return Optional.empty();
		}
		return Optional.of(roleAssignments.findAllByUserId(userId).stream()
				.map(a -> a.getRole().getName())
				.collect(Collectors.toUnmodifiableSet()));
	}

	private User createOrFetch(String studentId) {
		try {
			return users.saveAndFlush(User.forStudentId(studentId));
		} catch (DataIntegrityViolationException e) {
			return users.findByStudentId(studentId).orElseThrow(() -> e);
		}
	}

	/** Every signed-in user is a STUDENT. The role row may not exist yet when seeding is off. */
	private void ensureStudentRole(User user) {
		for (int attempt = 1; !hasStudentRole(user); attempt++) {
			try {
				Role student = roles.findById(RoleName.STUDENT)
						.orElseGet(() -> roles.save(new Role(RoleName.STUDENT)));
				roleAssignments.save(new RoleAssignment(user, student, null));
			} catch (DataIntegrityViolationException e) {
				// A simultaneous sign-in created the role or the assignment first. Look again, and
				// give up only if it is still missing, so a different integrity error is not hidden.
				if (attempt >= 2 && !hasStudentRole(user)) {
					throw e;
				}
			}
		}
	}

	private boolean hasStudentRole(User user) {
		return roleAssignments.existsByUserIdAndRoleNameAndSocietyIsNull(user.getId(), RoleName.STUDENT);
	}
}
