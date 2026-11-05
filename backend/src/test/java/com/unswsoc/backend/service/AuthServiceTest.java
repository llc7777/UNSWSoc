package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.config.AuthenticatedWallet;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.exception.RefusalReason;
import com.unswsoc.backend.exception.SignInRefusedException;
import com.unswsoc.backend.exception.SignInUnavailableException;
import com.unswsoc.backend.vc.PresentationRequest;
import com.unswsoc.backend.vc.PresentationProfile;
import com.unswsoc.backend.vc.PresentationResult;
import com.unswsoc.backend.vc.PresentationStatus;
import com.unswsoc.backend.vc.VcPlatformClient;
import com.unswsoc.backend.vc.VcPlatformException;
import com.unswsoc.backend.vc.VerifiedClaims;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.TestVcRequestStore;
import java.time.Clock;
import java.time.Instant;
import java.time.Duration;
import java.util.concurrent.Executors;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import java.util.stream.Stream;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.http.HttpStatus;


/** Database-free checks of the sign-in decision. SignInRefusalTest covers the same through HTTP. */
class AuthServiceTest {

	private static final String REQUEST_ID = "req-1";
	private static final Instant VERIFIED_AT = Instant.parse("2026-10-15T00:00:00Z");

	private final VcPlatformClient vc = mock(VcPlatformClient.class);
	private final UserService users = mock(UserService.class);
	private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
	private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
	private final SessionAuthenticationStrategy csrf = mock(SessionAuthenticationStrategy.class);
	private final Clock clock = mock(Clock.class);
	private final SignInAdmission admission = new SignInAdmission(clock,
			new SignInAdmissionProperties(32, 12, Duration.ofSeconds(5), Duration.ofMinutes(10)), true);
	private final RedisSignInCoordinator coordinator = mock(RedisSignInCoordinator.class);
	private final AuthService service = new AuthService(vc, users, checkLog, contexts, csrf, admission, coordinator);

	private final MockHttpServletRequest req = new MockHttpServletRequest();
	private final MockHttpServletResponse res = new MockHttpServletResponse();
	private final MockHttpSession session = new MockHttpSession();

	@BeforeEach
	void startedInThisBrowser() {
		when(clock.instant()).thenReturn(VERIFIED_AT);
		when(coordinator.isBound(session.getId(), REQUEST_ID)).thenReturn(true);
		when(coordinator.clear(anyString(), anyString())).thenReturn(true);
		when(coordinator.start(anyString(), any(), any())).thenAnswer(invocation -> {
			Supplier<PresentationRequest> factory = invocation.getArgument(2);
			PresentationRequest started = factory.get();
			when(coordinator.isBound(invocation.getArgument(0), started.requestId())).thenReturn(true);
			return started;
		});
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

		verifyNoInteractions(users, contexts, csrf);
		assertThat(session.getAttribute(AuthService.PENDING_REQUEST)).isEqualTo(REQUEST_ID);
	}

	@Test
	void competingPollCannotInvalidateTheWinningBrowserSession() {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.refused(PresentationStatus.INVALID, "REQUEST_NOT_FOUND", true));

		assertRefused(RefusalReason.INVALID);

		assertThat(session.isInvalid()).isFalse();
		verifyNoInteractions(users, contexts, csrf);
	}

	@Test
	void onlyThePollThatConsumedTheRequestLogsItsRefusal() {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.refused(PresentationStatus.EXPIRED, "FRESHNESS_CHECK_FAILED", true));
		// Two polls saw the same final result; the request can only be consumed once.
		when(coordinator.clear(anyString(), anyString())).thenReturn(true, false);
		var otherSession = new MockHttpSession();
		var otherReq = new MockHttpServletRequest();
		otherReq.setSession(otherSession);
		when(coordinator.isBound(otherSession.getId(), REQUEST_ID)).thenReturn(true);

		assertThatThrownBy(() -> service.completeSignIn(REQUEST_ID, req, res)).isInstanceOf(SignInRefusedException.class);
		assertThatThrownBy(() -> service.completeSignIn(REQUEST_ID, otherReq, new MockHttpServletResponse()))
				.isInstanceOf(SignInRefusedException.class);

		verify(checkLog, times(1)).record(CredentialCheckAction.SIGN_IN, CredentialCheckResult.REFUSED,
				"FRESHNESS_CHECK_FAILED", null, null, null);
	}

	@Test
	void aRequestThatWasNeverBoundOrIsUnknownIsNotLogged() {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.refused(PresentationStatus.INVALID, "REQUEST_NOT_FOUND", true));
		assertRefused(RefusalReason.INVALID);

		var stranger = new MockHttpServletRequest();
		stranger.setSession(new MockHttpSession());
		assertThatThrownBy(() -> service.completeSignIn(REQUEST_ID, stranger, new MockHttpServletResponse()))
				.isInstanceOf(SignInRefusedException.class);

		verifyNoInteractions(checkLog);
	}

	@Test
	void anotherInstanceCannotFinalizeOrInvalidateAnInFlightSuccessfulSignIn() throws Exception {
		var requests = new TestVcRequestStore();
		var firstClient = new SimulatedVcPlatformClient(Clock.systemUTC(), requests);
		var secondClient = new SimulatedVcPlatformClient(Clock.systemUTC(), requests);
		var firstService = new AuthService(firstClient, users, checkLog, contexts, csrf, admission, coordinator);
		var secondService = new AuthService(secondClient, users, checkLog, contexts, csrf, admission, coordinator);
		String id = firstService.startSignIn(req).requestId();
		firstClient.present(id, SimulatedOutcome.VALID, "z1234567");
		UUID userId = UUID.randomUUID();
		CountDownLatch accountStarted = new CountDownLatch(1);
		CountDownLatch releaseAccount = new CountDownLatch(1);
		when(users.findOrCreateAccount("z1234567")).thenAnswer(invocation -> {
			accountStarted.countDown();
			if (!releaseAccount.await(5, TimeUnit.SECONDS)) {
				throw new IllegalStateException("Test account was not released");
			}
			return new UserService.Account(userId, true, "z1234567", true);
		});
		when(users.rolesOf(userId)).thenReturn(Optional.of(Set.of(RoleName.STUDENT)));
		when(users.recordSignInVerification(userId)).thenReturn(VERIFIED_AT);

		try (var workers = Executors.newSingleThreadExecutor()) {
			var winner = workers.submit(() -> firstService.completeSignIn(id, req, res));
			try {
				assertThat(accountStarted.await(5, TimeUnit.SECONDS)).isTrue();
				var competingRequest = new MockHttpServletRequest();
				competingRequest.setSession(session);
				assertThatThrownBy(() -> secondService.completeSignIn(id, competingRequest, new MockHttpServletResponse()))
						.isInstanceOf(SignInRefusedException.class);
				assertThat(session.isInvalid()).isFalse();
			} finally {
				releaseAccount.countDown();
			}
			assertThat(winner.get(5, TimeUnit.SECONDS)).isPresent();
		}
		verify(users).recordSignInVerification(userId);
		verify(contexts).saveContext(any(), any(), any());
		assertThat(session.isInvalid()).isFalse();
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
		verifyNoInteractions(vc, users, contexts, csrf);
	}

	@Test
	void eduVcDownAtStartIsRetryableAndDoesNotBindARequest() {
		when(vc.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE))
				.thenThrow(new VcPlatformException("EDU_VC could not start a presentation request"));
		var fresh = new MockHttpServletRequest();

		assertThatThrownBy(() -> service.startSignIn(fresh))
				.isInstanceOfSatisfying(SignInUnavailableException.class,
						e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		assertThat(fresh.getSession().getAttribute(AuthService.PENDING_REQUEST)).isNull();
		verifyNoInteractions(users, contexts, csrf);
	}

	@Test
	void validResultCreatesAccountAndSession() {
		UUID userId = validResultFor("z1234567", true);
		String preAuthId = session.getId();
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.refused(PresentationStatus.FAILED, "RUNTIME_UNAVAILABLE", false),
				PresentationResult.valid(new VerifiedClaims("unsw", "z1234567"), false));
		assertThatThrownBy(() -> service.completeSignIn(REQUEST_ID, req, res))
				.isInstanceOfSatisfying(SignInUnavailableException.class,
						e -> assertThat(e.status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
		assertThat(session.isInvalid()).isFalse();
		assertThat(session.getId()).isEqualTo(preAuthId);
		assertThat(session.getAttribute(AuthService.PENDING_REQUEST)).isEqualTo(REQUEST_ID);
		verify(coordinator, never()).clear(anyString(), anyString());
		verifyNoInteractions(users, contexts, csrf);

		var signedIn = service.completeSignIn(REQUEST_ID, req, res).orElseThrow();

		verify(users).recordSignInVerification(userId);
		verify(contexts).saveContext(any(), any(), any());
		verify(csrf).onAuthentication(any(), any(), any());
		assertThat(req.getSession().getId()).isNotEqualTo(preAuthId);
		assertThat(req.getSession().getAttribute(AuthService.PENDING_REQUEST)).isNull();
		assertThat(((SessionUser) signedIn.authentication().getPrincipal()).userId()).isEqualTo(userId);
	}

	@ParameterizedTest
	@MethodSource("validStudentIdentifiers")
	void firstSignInIsReportedWithTheStoredClaim(String studentId) {
		validResultFor(studentId, true);

		var signedIn = service.completeSignIn(REQUEST_ID, req, res).orElseThrow();

		assertThat(signedIn.firstSignIn()).isTrue();
		assertThat(signedIn.studentId()).isEqualTo(studentId);
		assertThat(signedIn.verifiedAt()).isEqualTo(VERIFIED_AT);
		assertThat(signedIn.toString()).doesNotContain(studentId);
	}

	@Test
	void returningStudentIsNotAFirstSignIn() {
		validResultFor("z1234567", false);

		assertThat(service.completeSignIn(REQUEST_ID, req, res).orElseThrow().firstSignIn()).isFalse();
	}

	@Test
	void receivingWalletComesFromVerifiedResultAndReplacesAnyOldSessionBinding() {
		UUID userId = validResultFor("z1234567", false);
		when(vc.fetchResult(REQUEST_ID)).thenReturn(new PresentationResult(PresentationStatus.VALID,
				new VerifiedClaims("unsw", "z1234567"), null, false, "h".repeat(43)));
		session.setAttribute(AuthenticatedWallet.SESSION_ATTRIBUTE,
				new AuthenticatedWallet(UUID.randomUUID(), "x".repeat(43), false));
		service.completeSignIn(REQUEST_ID, req, res).orElseThrow();
		var binding = (AuthenticatedWallet) req.getSession().getAttribute(AuthenticatedWallet.SESSION_ATTRIBUTE);
		assertThat(binding.userId()).isEqualTo(userId);
		assertThat(binding.thumbprint()).isEqualTo("h".repeat(43));
		assertThat(binding.simulated()).isFalse();
		assertThat(binding.toString()).doesNotContain("h".repeat(43));
	}

	@ParameterizedTest
	@MethodSource("invalidStudentIdentifiers")
	void invalidStudentIdentifierIsRefusedBeforeAnyAccountEffects(String studentId) {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.valid(new VerifiedClaims("unsw", studentId), true));

		assertRefused(RefusalReason.UNVERIFIABLE);
		assertThat(session.isInvalid()).isTrue();
	}

	static Stream<String> validStudentIdentifiers() {
		return Stream.of("z1234567", "opaque_" + "Ab9".repeat(12) + "X", "x".repeat(128),
				"\ud83d\ude00".repeat(64), "Case Sensitive\u00a0ID");
	}

	static Stream<String> invalidStudentIdentifiers() {
		return Stream.of(null, "", " ", " leading", "trailing ", "\u00a0id", "id\ufeff", "id\u0000x",
				"id\u001fx", "id\u007fx", "x".repeat(129), "\ud800", "id\udc00", "\ud83d\ude00".repeat(65));
	}

	private UUID validResultFor(String studentId, boolean created) {
		when(vc.fetchResult(REQUEST_ID)).thenReturn(
				PresentationResult.valid(new VerifiedClaims("unsw", studentId), true));
		UUID userId = UUID.randomUUID();
		when(users.findOrCreateAccount(studentId)).thenReturn(new UserService.Account(userId, created, studentId, true));
		when(users.rolesOf(userId)).thenReturn(Optional.of(Set.of(RoleName.STUDENT)));
		when(users.recordSignInVerification(userId)).thenReturn(VERIFIED_AT);
		return userId;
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
