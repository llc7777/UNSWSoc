package com.unswsoc.backend.user;

import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.util.Optional;
import java.util.UUID;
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

	@Transactional
	public UserAccount findOrCreate(String studentId) {
		User user = users.findByStudentId(studentId)
				.orElseGet(() -> users.save(User.forStudentId(studentId)));
		ensureStudentRole(user);
		return account(user);
	}

	@Transactional(readOnly = true)
	public Optional<UserAccount> find(UUID id) {
		return users.findById(id).map(this::account);
	}

	/** Every signed-in user is a STUDENT. The role row may not exist yet when seeding is off. */
	private void ensureStudentRole(User user) {
		if (!roleAssignments.existsByUserIdAndRoleNameAndSocietyIsNull(user.getId(), RoleName.STUDENT)) {
			Role student = roles.findById(RoleName.STUDENT)
					.orElseGet(() -> roles.save(new Role(RoleName.STUDENT)));
			roleAssignments.save(new RoleAssignment(user, student, null));
		}
	}

	private UserAccount account(User user) {
		boolean admin = roleAssignments.existsByUserIdAndRoleNameAndSocietyIsNull(user.getId(), RoleName.ADMIN);
		return new UserAccount(user.getId(), admin ? GlobalRole.ADMIN : GlobalRole.STUDENT);
	}
}
