package com.unswsoc.backend.service;

import com.unswsoc.backend.identity.StudentIdentifier;
import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.config.AuthenticatedWallet;
import com.unswsoc.backend.config.RoleAuthorities;
import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.exception.RefusalReason;
import com.unswsoc.backend.exception.SignInRefusedException;
import com.unswsoc.backend.exception.SignInUnavailableException;
import com.unswsoc.backend.vc.PresentationProfile;
import com.unswsoc.backend.vc.PresentationRequest;
import com.unswsoc.backend.vc.PresentationResult;
import com.unswsoc.backend.vc.PresentationStatus;
import com.unswsoc.backend.vc.VcPlatformClient;
import com.unswsoc.backend.vc.VcPlatformException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.time.Instant;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;
import org.springframework.http.HttpStatus;


/**
 * User authentication and session management (AuthService in the backend architecture). Sign-in
 * is two steps: start an EDU_VC presentation request, then poll its result until it is final.
 */
@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	/** Session attribute binding a pending request to the browser that started it. */
	static final String PENDING_REQUEST = AuthService.class.getName() + ".pendingRequest";
	private static final String PENDING_PRESENTATION = AuthService.class.getName() + ".pendingPresentation";
	static final String SIGN_IN_PURPOSE = "Sign in to UNSWSoc as a current UNSW student";

	/**
	 * A completed sign-in. firstSignIn is true when this sign-in created the account. studentId (the one
	 * claim the account stores) and verifiedAt (the saved verification) are read back from the database
	 * so the user sees what was stored (H18CBANANA-4).
	 */
	public record SignedIn(
			Authentication authentication, boolean firstSignIn, String studentId, Instant verifiedAt) {

		@Override
		public String toString() {
			return "SignedIn[redacted]";
		}
	}

	/** Refusal codes for a request that never reached a credential check, so they are not logged as one. */
	private static final Set<String> NOT_A_CHECK = Set.of("REQUEST_NOT_BOUND", "REQUEST_NOT_FOUND");

	private final VcPlatformClient vc;
	private final UserService users;
	private final CredentialCheckLog checkLog;
	private final SecurityContextRepository contextRepository;
	private final SessionAuthenticationStrategy sessionStrategy;
	private final SignInAdmission admission;
	private final RedisSignInCoordinator coordinator;
	private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

	public AuthService(VcPlatformClient vc, UserService users, CredentialCheckLog checkLog,
			SecurityContextRepository contextRepository, SessionAuthenticationStrategy sessionStrategy,
			SignInAdmission admission, RedisSignInCoordinator coordinator) {
		this.vc = vc;
		this.users = users;
		this.checkLog = checkLog;
		this.contextRepository = contextRepository;
		this.sessionStrategy = sessionStrategy;
		this.admission = admission;
		this.coordinator = coordinator;
	}

	public PresentationRequest startSignIn(HttpServletRequest req) {
		HttpSession session = req.getSession();
		PresentationRequest request = coordinator.start(session.getId(), admission.browserCooldown(), () -> {
			UUID ticket = admission.reserve();
			PresentationRequest started;
			try {
				started = vc.startPresentation(PresentationProfile.STUDENT_SIGN_IN, SIGN_IN_PURPOSE);
			} catch (VcPlatformException e) {
				log.warn("event=signin_start_unavailable requestId={}", RequestIdFilter.current());
				throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, 5);
			}
			admission.started(ticket, started.expiresAt());
			return started;
		});
		// Session attributes are a cache; Redis coordination owns the browser binding.
		session.setAttribute(PENDING_REQUEST, request.requestId());
		session.setAttribute(PENDING_PRESENTATION, request);
		return request;
	}

	/**
	 * Empty while the wallet has not answered. Runtime outages retain the request and throw
	 * SignInUnavailableException; credential refusals throw SignInRefusedException before account/session effects.
	 */
	public Optional<SignedIn> completeSignIn(String requestId, HttpServletRequest req, HttpServletResponse res) {
		HttpSession session = req.getSession(false);
		if (session == null || !coordinator.isBound(session.getId(), requestId)) {
			// Only the browser that started a request can complete it, so a requestId seen in
			// someone else's QR code cannot be used to take over their sign-in.
			throw refuse(RefusalReason.INVALID, "REQUEST_NOT_BOUND", null);
		}

		PresentationResult result = vc.fetchResult(requestId);
		if (result.status() == PresentationStatus.PENDING) {
			return Optional.empty();
		}
		if ("RUNTIME_UNAVAILABLE".equals(result.reasonCode())) {
			// Retain this browser's request for a retry. No account or authentication callback has started.
			throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, 2);
		}
		if (!result.isValid()) {
			// A competing poll must not invalidate the winning instance's browser session.
			HttpSession refusedSession = !"REQUEST_NOT_FOUND".equals(result.reasonCode())
					&& coordinator.clear(session.getId(), requestId) ? session : null;
			throw refuse(RefusalReason.from(result.status()), result.reasonCode(), refusedSession);
		}

		String studentId = result.claims().studentId();
		if (!StudentIdentifier.isValid(studentId)) {
			// Refuse invalid claims before account, role, verification or authentication effects.
			throw refuse(RefusalReason.UNVERIFIABLE, "STUDENT_ID_INVALID",
					coordinator.clear(session.getId(), requestId) ? session : null);
		}

		UserService.Account account = users.findOrCreateAccount(studentId);
		if (!account.active()) {
			// A suspended account gets no session and no new verification record.
			throw refuse(RefusalReason.ACCOUNT_SUSPENDED, "ACCOUNT_SUSPENDED",
					coordinator.clear(session.getId(), requestId) ? session : null, account.userId());
		}
		Set<RoleName> roles = users.rolesOf(account.userId()).orElseThrow();
		Instant verifiedAt = users.recordSignInVerification(account.userId());
		if (!coordinator.clear(session.getId(), requestId)) {
			throw refuse(RefusalReason.INVALID, "REQUEST_NOT_BOUND", null);
		}
		checkLog.record(CredentialCheckAction.SIGN_IN, CredentialCheckResult.PASSED, CredentialCheckLog.VERIFIED,
				account.userId(), null, null);
		session.removeAttribute(PENDING_REQUEST);
		session.removeAttribute(PENDING_PRESENTATION);
		Authentication auth = establishSession(new SessionUser(account.userId()), roles, req, res);
		session.removeAttribute(AuthenticatedWallet.SESSION_ATTRIBUTE);
		String walletKey = result.holderKeyThumbprint();
		if (result.simulated()) {
			// Explicit test-mode identity, never accepted by the real issuer.
			walletKey = java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(
					java.nio.ByteBuffer.allocate(32).putLong(account.userId().getMostSignificantBits())
							.putLong(account.userId().getLeastSignificantBits()).array());
		}
		if (walletKey != null) {
			session.setAttribute(AuthenticatedWallet.SESSION_ATTRIBUTE,
					new AuthenticatedWallet(account.userId(), walletKey, result.simulated()));
		}
		return Optional.of(new SignedIn(auth, account.created(), account.studentId(), verifiedAt));
	}

	/** Ends the pre-auth session so a refusal leaves no session behind. */
	private SignInRefusedException refuse(RefusalReason reason, String vcCode, HttpSession session) {
		return refuse(reason, vcCode, session, null);
	}

	private SignInRefusedException refuse(RefusalReason reason, String vcCode, HttpSession session, UUID userId) {
		// An unbound or unknown request ID means no credential was checked, and anyone can send one, so it is
		// a warning line only: the permanent log records checks, not guesses. A presentation also gets one entry
		// however many polls see its final result: only the poll that consumed the request (the one holding a
		// session to end, see coordinator.clear) records it, so overlapping polls cannot log it twice.
		if (session != null && !NOT_A_CHECK.contains(vcCode)) {
			checkLog.record(CredentialCheckAction.SIGN_IN, CredentialCheckResult.REFUSED, vcCode, userId, null, null);
		}
		if (session != null) {
			session.invalidate();
		}
		// Reason codes and the request ID only (Storyboard 2). Never claims or student IDs.
		log.warn("event=signin_refused reason={} vcCode={} requestId={}",
				reason.code(), vcCode, RequestIdFilter.current());
		return new SignInRefusedException(reason);
	}

	private Authentication establishSession(
			SessionUser principal, Set<RoleName> roles, HttpServletRequest req, HttpServletResponse res) {
		// Rotate the pre-auth session ID to block fixation.
		req.changeSessionId();
		var auth = UsernamePasswordAuthenticationToken.authenticated(principal, null, RoleAuthorities.of(roles));
		var context = holder.createEmptyContext();
		context.setAuthentication(auth);
		holder.setContext(context);
		contextRepository.saveContext(context, req, res);
		// New session, new CSRF token: the token issued before sign-in is retired.
		sessionStrategy.onAuthentication(auth, req, res);
		return auth;
	}
}
