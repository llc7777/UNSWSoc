package com.unswsoc.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.credential.CredentialService;
import com.unswsoc.backend.credential.StudentClaims;
import com.unswsoc.backend.credential.VerificationOutcome;
import com.unswsoc.backend.credential.VerificationStatus;
import com.unswsoc.backend.user.UserService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.web.context.SecurityContextRepository;

/** Database-free checks of the refusal path. SignInRefusalTest covers the same through HTTP. */
class AuthServiceTest {

	private final CredentialService credentials = mock(CredentialService.class);
	private final UserService users = mock(UserService.class);
	private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
	private final AuthService service = new AuthService(credentials, users, contexts);

	private final MockHttpServletRequest req = new MockHttpServletRequest();
	private final MockHttpServletResponse res = new MockHttpServletResponse();

	@ParameterizedTest
	@EnumSource(value = VerificationStatus.class, names = "VALID", mode = EnumSource.Mode.EXCLUDE)
	void refusalTouchesNoAccountOrSession(VerificationStatus status) {
		when(credentials.verify(any())).thenReturn(new VerificationOutcome(status, new StudentClaims("z9999123", "X")));

		assertThatThrownBy(() -> service.signIn("stub", req, res))
				.isInstanceOfSatisfying(SignInRefusedException.class,
						e -> assertThat(e.reason()).isEqualTo(RefusalReason.from(status)));

		verifyNoInteractions(users, contexts);
		assertThat(req.getSession(false)).isNull();
	}

	@Test
	void verifierExceptionIsRefusedAsUnverifiable() {
		when(credentials.verify(any())).thenThrow(new IllegalStateException("boom"));

		assertThatThrownBy(() -> service.signIn("stub", req, res))
				.isInstanceOfSatisfying(SignInRefusedException.class,
						e -> assertThat(e.reason()).isEqualTo(RefusalReason.UNVERIFIABLE));

		verifyNoInteractions(users, contexts);
	}

	@Test
	void nullOutcomeIsRefusedAsUnverifiable() {
		when(credentials.verify(any())).thenReturn(null);

		assertThatThrownBy(() -> service.signIn("stub", req, res))
				.isInstanceOfSatisfying(SignInRefusedException.class,
						e -> assertThat(e.reason()).isEqualTo(RefusalReason.UNVERIFIABLE));

		verifyNoInteractions(users, contexts);
	}

}
