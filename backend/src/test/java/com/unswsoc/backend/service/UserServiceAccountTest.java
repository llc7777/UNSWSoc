package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

/** Database-free checks of when findOrCreateAccount reports a new account (H18CBANANA-4). */
class UserServiceAccountTest {

	private static final String ZID = "z1234567";
	private static final Instant NOW = Instant.parse("2026-12-31T13:00:00.123456789Z");

	private final UserRepository users = mock(UserRepository.class);
	private final RoleRepository roles = mock(RoleRepository.class);
	private final RoleAssignmentRepository assignments = mock(RoleAssignmentRepository.class);
	private final CredentialVerificationResultRepository verifications = mock(CredentialVerificationResultRepository.class);
	private final UserService service = new UserService(users, roles, assignments, verifications,
			Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	void firstSignInCreatesTheAccount() {
		User saved = User.forStudentId(ZID);
		when(users.findByStudentId(ZID)).thenReturn(Optional.empty());
		when(users.saveAndFlush(any())).thenReturn(saved);
		hasStudentRole();

		var account = service.findOrCreateAccount(ZID);

		assertThat(account.created()).isTrue();
		assertThat(account.studentId()).isEqualTo(ZID);
		assertThat(account.toString()).doesNotContain(ZID);
	}

	@Test
	void signInVerificationUsesSharedClockAndSavesOnlyOutcomeMetadata() {
		UUID userId = UUID.randomUUID();
		when(users.getReferenceById(userId)).thenReturn(User.forStudentId(ZID));
		var saved = ArgumentCaptor.forClass(CredentialVerificationResult.class);

		Instant verifiedAt = service.recordSignInVerification(userId);

		assertThat(verifiedAt).isEqualTo(Instant.parse("2026-12-31T13:00:00.123456Z"));
		verify(verifications).save(saved.capture());
		assertThat(saved.getValue().getVerificationPurpose()).isEqualTo(VerificationPurpose.STUDENT_ELIGIBILITY);
		assertThat(saved.getValue().getVerificationStatus()).isEqualTo(VerificationStatus.VALID);
		assertThat(saved.getValue().getApplication()).isNull();
		assertThat(saved.getValue().getVerifiedAt()).isEqualTo(verifiedAt);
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
