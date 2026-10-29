package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.config.SessionUser;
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
import java.time.Clock;
import java.time.Duration;
import java.net.URI;
import java.util.ArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.http.HttpStatus;


/** Database-free checks of the sign-in decision. SignInRefusalTest covers the same through HTTP. */
class AuthServiceTest {

	private static final String REQUEST_ID = "req-1";
	private static final Instant VERIFIED_AT = Instant.parse("2026-10-15T00:00:00Z");

	private final VcPlatformClient vc = mock(VcPlatformClient.class);
	private final UserService users = mock(UserService.class);
	private final SecurityContextRepository contexts = mock(SecurityContextRepository.class);
	private final SessionAuthenticationStrategy csrf = mock(SessionAuthenticationStrategy.class);
	private final Clock clock = mock(Clock.class);
	private final SignInAdmission admission = new SignInAdmission(clock,
			new SignInAdmissionProperties(32, 12, Duration.ofSeconds(5), Duration.ofMinutes(10)), true);
	private final AuthService service = new AuthService(vc, users, contexts, csrf, clock, admission);

	private final MockHttpServletRequest req = new MockHttpServletRequest();
	private final MockHttpServletResponse res = new MockHttpServletResponse();
	private final MockHttpSession session = new MockHttpSession();

	@BeforeEach
	void startedInThisBrowser() {
		when(clock.instant()).thenReturn(VERIFIED_AT);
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
	void anotherInstanceCannotFinalizeOrInvalidateAnInFlightSuccessfulSignIn() throws Exception {
		var requests = new TestVcRequestStore();
		var firstClient = new SimulatedVcPlatformClient(Clock.systemUTC(), requests);
		var secondClient = new SimulatedVcPlatformClient(Clock.systemUTC(), requests);
		var firstService = new AuthService(firstClient, users, contexts, csrf);
		var secondService = new AuthService(secondClient, users, contexts, csrf);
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
	void repeatedStartsReuseTheActiveRequest() {
		PresentationRequest started = stubStart("new-request", VERIFIED_AT.plusSeconds(120));
		assertThat(service.startSignIn(req)).isSameAs(started);
		assertThat(service.startSignIn(req)).isSameAs(started);
		org.mockito.Mockito.verify(vc, org.mockito.Mockito.times(1))
				.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE);
		assertThat(session.getAttribute(AuthService.PENDING_REQUEST)).isEqualTo("new-request");
	}

	@Test
	void concurrentStartsInTheSameBrowserAllocateOnlyOnce() throws Exception {
		PresentationRequest started = stubStart("new-request", VERIFIED_AT.plusSeconds(120));
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var results = new ArrayList<Future<PresentationRequest>>();
			for (int i = 0; i < 8; i++) {
				results.add(pool.submit(() -> {
					var sameBrowser = new MockHttpServletRequest();
					sameBrowser.setSession(session);
					return service.startSignIn(sameBrowser);
				}));
			}
			for (var result : results) {
				assertThat(result.get()).isSameAs(started);
			}
		}
		org.mockito.Mockito.verify(vc, org.mockito.Mockito.times(1))
				.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE);
	}

	@Test
	void expiredRequestIsReplacedOnlyAfterItsDeadline() {
		stubStart("old", VERIFIED_AT.plusSeconds(120));
		service.startSignIn(req);
		when(clock.instant()).thenReturn(VERIFIED_AT.plusSeconds(120));
		PresentationRequest replacement = stubStart("new", VERIFIED_AT.plusSeconds(240));
		assertThat(service.startSignIn(req)).isSameAs(replacement);
		assertThat(session.getAttribute(AuthService.PENDING_REQUEST)).isEqualTo("new");
	}

	@Test
	void failedStartsCannotBeRetriedImmediatelyInOneBrowser() {
		when(vc.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE))
				.thenThrow(new VcPlatformException("unavailable"));
		assertThatThrownBy(() -> service.startSignIn(req)).isInstanceOf(SignInUnavailableException.class);
		assertThatThrownBy(() -> service.startSignIn(req))
				.isInstanceOfSatisfying(SignInUnavailableException.class, e -> {
					assertThat(e.status()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS);
					assertThat(e.retryAfterSeconds()).isEqualTo(5);
				});
		org.mockito.Mockito.verify(vc, org.mockito.Mockito.times(1))
				.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE);
		assertThat(session.isInvalid()).isFalse();
	}

	private PresentationRequest stubStart(String id, Instant expiresAt) {
		PresentationRequest started = new PresentationRequest(id, PresentationProfile.STUDENT_SIGN_IN,
				URI.create("openid4vp://authorize"), expiresAt, false);
		when(vc.startPresentation(PresentationProfile.STUDENT_SIGN_IN, AuthService.SIGN_IN_PURPOSE)).thenReturn(started);
		return started;
	}

	@Test
	void validResultCreatesAccountAndSession() {
		UUID userId = validResultFor("z1234567", true);
		String preAuthId = session.getId();

		var signedIn = service.completeSignIn(REQUEST_ID, req, res).orElseThrow();

		verify(users).recordSignInVerification(userId);
		verify(contexts).saveContext(any(), any(), any());
		verify(csrf).onAuthentication(any(), any(), any());
		assertThat(req.getSession().getId()).isNotEqualTo(preAuthId);
		assertThat(req.getSession().getAttribute(AuthService.PENDING_REQUEST)).isNull();
		assertThat(((SessionUser) signedIn.authentication().getPrincipal()).userId()).isEqualTo(userId);
	}

	@Test
	void firstSignInIsReportedWithTheStoredClaim() {
		validResultFor("z1234567", true);

		var signedIn = service.completeSignIn(REQUEST_ID, req, res).orElseThrow();

		assertThat(signedIn.firstSignIn()).isTrue();
		assertThat(signedIn.studentId()).isEqualTo("z1234567");
		assertThat(signedIn.verifiedAt()).isEqualTo(VERIFIED_AT);
		assertThat(signedIn.toString()).doesNotContain("z1234567");
	}

	@Test
	void returningStudentIsNotAFirstSignIn() {
		validResultFor("z1234567", false);

		assertThat(service.completeSignIn(REQUEST_ID, req, res).orElseThrow().firstSignIn()).isFalse();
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
