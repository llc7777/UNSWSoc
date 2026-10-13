package com.unswsoc.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.user.GlobalRole;
import com.unswsoc.backend.user.UserAccount;
import com.unswsoc.backend.user.UserService;
import com.unswsoc.backend.vc.PresentationProfile;
import com.unswsoc.backend.vc.PresentationResult;
import com.unswsoc.backend.vc.PresentationStatus;
import com.unswsoc.backend.vc.VcPlatformClient;
import com.unswsoc.backend.vc.VcPlatformException;
import com.unswsoc.backend.vc.VerifiedClaims;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;

/** Database-free checks of the sign-in decision. SignInRefusalTest covers the same through HTTP. */
class AuthServiceTest {

	private static final String REQUEST_ID = "req-1";

	private final VcPlatformClient vc = mock(VcPlatformClient.class);
	private final UserService users = mock(UserService.class);
	private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
	private final AuthService service = new AuthService(vc, users, contexts);

	private final MockHttpServletRequest req = new MockHttpServletRequest();
	private final MockHttpServletResponse res = new MockHttpServletResponse();
	private final MockHttpSession session = new MockHttpSession();

	@BeforeEach
	void startedInThisBrowser() {
		session.setAttribute(AuthService.PENDING_REQUEST, REQUEST_ID);
		req.setSession(session);
	}

	/** signIn sets the thread's security context; leaking it would sign in later tests on this thread. */
	@AfterEach
	void clearSecurityContext() {
		SecurityContextHolder.clearContext();
	}

	@ParameterizedTest
	@EnumSource(value = PresentationStatus.class, names = {"VALID", "PENDING"}, mode = EnumSource.Mode.EXCLUDE)
	void refusalTouchesNoAccountAndEndsThePreAuthSession(PresentationStatus status) {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(PresentationResult.refused(status, "SOME_CODE", true));

		assertRefused(RefusalReason.from(status));
		assertThat(session.isInvalid()).isTrue();
	}

	@Test
	void pendingResultChangesNothing() {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(PresentationResult.pending(true));

		assertThat(service.completeSignIn(REQUEST_ID, req, res)).isEmpty();

		verifyNoInteractions(users, contexts);
		assertThat(session.getAttribute(AuthService.PENDING_REQUEST)).isEqualTo(REQUEST_ID);
	}

	@Test
	void requestStartedInAnotherBrowserIsRefusedWithoutAskingEduVc() {
		assertRefused(RefusalReason.INVALID, "someone-elses-request");

		verifyNoInteractions(vc);
	}

	@Test
	void missingSessionIsRefused() {
		req.setSession(null);
		var fresh = new MockHttpServletRequest();

		assertThatThrownBy(() -> service.completeSignIn(REQUEST_ID, fresh, res))
				.isInstanceOf(SignInRefusedException.class);
		verifyNoInteractions(vc, users, contexts);
	}

	@Test
	void eduVcDownAtStartIsRefusedAsUnverifiable() {
		when(vc.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE))
				.thenThrow(new VcPlatformException("EDU_VC could not start a presentation request"));
		var fresh = new MockHttpServletRequest();

		assertThatThrownBy(() -> service.startSignIn(fresh))
				.isInstanceOfSatisfying(SignInRefusedException.class,
						e -> assertThat(e.reason()).isEqualTo(RefusalReason.UNVERIFIABLE));
		assertThat(fresh.getSession(false)).isNull();
	}

	@Test
	void clientExceptionIsRefusedAsUnverifiable() {
		when(vc.fetchResult(REQUEST_ID)).thenThrow(new IllegalStateException("boom"));

		assertRefused(RefusalReason.UNVERIFIABLE);
	}

	@Test
	void nullResultIsRefusedAsUnverifiable() {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(null);

		assertRefused(RefusalReason.UNVERIFIABLE);
	}

	@Test
	void validResultCreatesAccountAndSession() {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.valid(new VerifiedClaims("unsw", "z1234567"), true));
		when(users.findOrCreate("z1234567")).thenReturn(new UserAccount(UUID.randomUUID(), GlobalRole.STUDENT));
		String preAuthId = session.getId();

		assertThat(service.completeSignIn(REQUEST_ID, req, res)).isPresent();

		verify(contexts).saveContext(any(), any(), any());
		assertThat(req.getSession().getId()).isNotEqualTo(preAuthId);
		assertThat(req.getSession().getAttribute(AuthService.PENDING_REQUEST)).isNull();
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = " ")
	void validResultWithoutStudentIdIsRefusedAndCreatesNothing(String studentId) {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.valid(new VerifiedClaims("unsw", studentId), true));

		assertRefused(RefusalReason.UNVERIFIABLE);
		assertThat(session.isInvalid()).isTrue();
	}

	private void assertRefused(RefusalReason expected) {
		assertRefused(expected, REQUEST_ID);
	}

	private void assertRefused(RefusalReason expected, String requestId) {
		assertThatThrownBy(() -> service.completeSignIn(requestId, req, res))
				.isInstanceOfSatisfying(SignInRefusedException.class, e -> assertThat(e.reason()).isEqualTo(expected));
		verifyNoInteractions(users, contexts);
	}
}
