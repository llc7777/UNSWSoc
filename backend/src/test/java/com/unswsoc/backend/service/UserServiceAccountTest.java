package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

/** Database-free checks of when findOrCreateAccount reports a new account (H18CBANANA-4). */
class UserServiceAccountTest {

	private static final String ZID = "z1234567";

	private final UserRepository users = mock(UserRepository.class);
	private final RoleRepository roles = mock(RoleRepository.class);
	private final RoleAssignmentRepository assignments = mock(RoleAssignmentRepository.class);
	private final UserService service = new UserService(users, roles, assignments);

	@Test
	void firstSignInCreatesTheAccount() {
		User saved = User.forStudentId(ZID);
		when(users.findByStudentId(ZID)).thenReturn(Optional.empty());
		when(users.saveAndFlush(any())).thenReturn(saved);
		hasStudentRole();

		assertThat(service.findOrCreateAccount(ZID).created()).isTrue();
	}

	@Test
	void returningStudentReusesTheAccount() {
		when(users.findByStudentId(ZID)).thenReturn(Optional.of(User.forStudentId(ZID)));
		hasStudentRole();

		assertThat(service.findOrCreateAccount(ZID).created()).isFalse();
		verify(users, never()).saveAndFlush(any());
	}

	@Test
	void losingASimultaneousFirstSignInIsNotReportedAsCreated() {
		when(users.findByStudentId(ZID)).thenReturn(Optional.empty(), Optional.of(User.forStudentId(ZID)));
		when(users.saveAndFlush(any())).thenThrow(new DataIntegrityViolationException("uk_user_student_id"));
		hasStudentRole();

		assertThat(service.findOrCreateAccount(ZID).created()).isFalse();
	}

	private void hasStudentRole() {
		when(assignments.existsByUserIdAndRoleNameAndSocietyIsNull(any(), any(RoleName.class))).thenReturn(true);
	}
}
