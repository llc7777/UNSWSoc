package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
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
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;

/** Database-free checks of when findOrCreateAccount reports a new account (H18CBANANA-4). */
class UserServiceAccountTest {

	private static final String ZID = "z1234567";

	private final UserRepository users = mock(UserRepository.class);
	private final RoleRepository roles = mock(RoleRepository.class);
	private final RoleAssignmentRepository assignments = mock(RoleAssignmentRepository.class);
	private final CredentialVerificationResultRepository verifications = mock(CredentialVerificationResultRepository.class);
	private final UserService service = new UserService(users, roles, assignments, verifications);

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
	void signInVerificationIsSavedAsOutcomeMetadataOnly() {
		UUID userId = UUID.randomUUID();
		when(users.getReferenceById(userId)).thenReturn(User.forStudentId(ZID));
		var saved = ArgumentCaptor.forClass(CredentialVerificationResult.class);

		Instant verifiedAt = service.recordSignInVerification(userId);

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

	@ParameterizedTest
	@ValueSource(strings = {"Z1234567", " z1234567 ", "\tZ1234567\n"})
	void equivalentVariantsAreLookedUpAndStoredAsTheCanonicalId(String variant) {
		when(users.findByStudentId(ZID)).thenReturn(Optional.of(User.forStudentId(ZID)));
		hasStudentRole();

		var account = service.findOrCreateAccount(variant);

		assertThat(account.created()).isFalse();
		assertThat(account.studentId()).isEqualTo(ZID);
		verify(users).findByStudentId(ZID);
		verify(users, never()).saveAndFlush(any());
	}

	@ParameterizedTest
	@ValueSource(strings = {"Z1234567", " z1234567 "})
	void newAccountForAVariantIsStoredCanonically(String variant) {
		when(users.findByStudentId(ZID)).thenReturn(Optional.empty());
		when(users.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
		hasStudentRole();

		assertThat(service.findOrCreateAccount(variant).studentId()).isEqualTo(ZID);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "z1", "z12345678", "not-a-zid"})
	void malformedIdNeverReachesTheRepository(String bad) {
		assertThatThrownBy(() -> service.findOrCreateAccount(bad)).isInstanceOf(IllegalArgumentException.class);

		verifyNoInteractions(users);
	}

	@Test
	void userEntityRefusesAnythingButACanonicalZid() {
		assertThat(User.forStudentId(" Z1234567 ").getStudentId()).isEqualTo(ZID);
		assertThatThrownBy(() -> User.forStudentId("z12345678")).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> User.forStudentId(" ")).isInstanceOf(IllegalArgumentException.class);

		User unlinked = new User("Alice", "alice@example.test", com.unswsoc.backend.entity.UserStatus.ACTIVE);
		assertThatThrownBy(() -> unlinked.linkStudentId("bad")).isInstanceOf(IllegalArgumentException.class);
		assertThat(unlinked.getStudentId()).isNull();
		unlinked.linkStudentId("Z7654321");
		assertThat(unlinked.getStudentId()).isEqualTo("z7654321");
	}

	private void hasStudentRole() {
		when(assignments.existsByUserIdAndRoleNameAndSocietyIsNull(any(), any(RoleName.class))).thenReturn(true);
	}
}
