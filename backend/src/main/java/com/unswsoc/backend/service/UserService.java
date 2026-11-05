package com.unswsoc.backend.service;

import com.unswsoc.backend.identity.StudentIdentifier;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.exception.InvalidDisplayNameException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Account creation on first sign-in (H18CBANANA-4). Only ever called after a VALID result. */
@Service
public class UserService {

	/**
	 * The signed-in account, whether this sign-in is the one that created it, and the exact student identifier as stored
	 * in the users table. active is false for a suspended account, which may not sign in.
	 */
	public record Account(UUID userId, boolean created, String studentId, boolean active) {

		@Override
		public String toString() {
			return "Account[redacted]";
		}
	}

	private final UserRepository users;
	private final RoleRepository roles;
	private final RoleAssignmentRepository roleAssignments;
	private final CredentialVerificationResultRepository verifications;
	private final Clock clock;

	public UserService(UserRepository users, RoleRepository roles, RoleAssignmentRepository roleAssignments,
			CredentialVerificationResultRepository verifications, Clock clock) {
		this.users = users;
		this.roles = roles;
		this.roleAssignments = roleAssignments;
		this.verifications = verifications;
		this.clock = clock;
	}

	/** The user ID only, for callers that do not care whether the account is new. */
	public UUID findOrCreate(String studentId) {
		return findOrCreateAccount(studentId).userId();
	}

	/**
	 * Deliberately not one transaction: when two first sign-ins for the same student race, the loser's
	 * insert fails on a unique key, which would leave a shared transaction unusable. Each repository
	 * call is its own transaction, so the loser can roll back and read the winner's row. Only the
	 * winner reports created = true.
	 */
	public Account findOrCreateAccount(String studentId) {
		StudentIdentifier.requireValid(studentId);
		Optional<User> existing = users.findByStudentId(studentId);
		User user;
		boolean created;
		if (existing.isPresent()) {
			user = existing.get();
			created = false;
		} else {
			Optional<User> inserted = insert(studentId);
			created = inserted.isPresent();
			user = inserted.orElseGet(() -> users.findByStudentId(studentId).orElseThrow());
		}
		ensureStudentRole(user);
		return new Account(user.getId(), created, user.getStudentId(), user.getStatus() == UserStatus.ACTIVE);
	}

	/**
	 * Records that EDU_VC verified this user as a current student just now. Outcome metadata only:
	 * no claims, tokens or payloads (see CredentialVerificationResult). Returns the stored time.
	 */
	@Transactional
	public Instant recordSignInVerification(UUID userId) {
		Instant verifiedAt = clock.instant().truncatedTo(ChronoUnit.MICROS);
		verifications.save(new CredentialVerificationResult(users.getReferenceById(userId), null,
				VerificationPurpose.STUDENT_ELIGIBILITY, VerificationStatus.VALID, verifiedAt));
		return verifiedAt;
	}

	/** Shown in the profile menu, or empty if the account no longer exists. */
	@Transactional(readOnly = true)
	public Optional<String> displayNameOf(UUID userId) {
		return users.findById(userId).map(User::getDisplayName);
	}

	/** Saves the student's chosen display name and returns it as stored (H18CBANANA-53). */
	@Transactional
	public String changeDisplayName(UUID userId, String displayName) {
		User user = users.findById(userId)
				.orElseThrow(() -> new AccessDeniedException("Account no longer exists"));
		try {
			user.changeDisplayName(displayName);
		} catch (IllegalArgumentException invalid) {
			throw new InvalidDisplayNameException(invalid.getMessage());
		}
		return user.getDisplayName();
	}

	/** Whether the account is active or suspended right now, or empty if it no longer exists. */
	@Transactional(readOnly = true)
	public Optional<UserStatus> statusOf(UUID userId) {
		return users.findById(userId).map(User::getStatus);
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

	/** Empty when a simultaneous sign-in inserted the same student first. */
	private Optional<User> insert(String studentId) {
		try {
			return Optional.of(users.saveAndFlush(User.forStudentId(studentId)));
		} catch (DataIntegrityViolationException e) {
			if (users.findByStudentId(studentId).isEmpty()) {
				throw e;
			}
			return Optional.empty();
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
