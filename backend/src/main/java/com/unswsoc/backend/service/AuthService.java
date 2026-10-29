package com.unswsoc.backend.service;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.config.RoleAuthorities;
import com.unswsoc.backend.config.SessionUser;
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
import java.time.Clock;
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
import org.springframework.web.util.WebUtils;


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
	private static final String NEXT_START = AuthService.class.getName() + ".nextStart";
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

	private final VcPlatformClient vc;
	private final UserService users;
	private final SecurityContextRepository contextRepository;
	private final SessionAuthenticationStrategy sessionStrategy;
	private final Clock clock;
	private final SignInAdmission admission;
	private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

	public AuthService(VcPlatformClient vc, UserService users, SecurityContextRepository contextRepository,
			SessionAuthenticationStrategy sessionStrategy, Clock clock, SignInAdmission admission) {
		this.vc = vc;
		this.users = users;
		this.contextRepository = contextRepository;
		this.sessionStrategy = sessionStrategy;
		this.clock = clock;
		this.admission = admission;
	}

	public PresentationRequest startSignIn(HttpServletRequest req) {
		HttpSession session = req.getSession();
		synchronized (WebUtils.getSessionMutex(session)) {
			Instant now = clock.instant();
			if (session.getAttribute(PENDING_PRESENTATION) instanceof PresentationRequest pending
					&& now.isBefore(pending.expiresAt())) {
				return pending;
			}
			if (session.getAttribute(NEXT_START) instanceof Instant next && now.isBefore(next)) {
				throw new SignInUnavailableException(HttpStatus.TOO_MANY_REQUESTS, SignInAdmission.secondsUntil(now, next));
			}
			session.setAttribute(NEXT_START, now.plus(admission.browserCooldown()));
			UUID ticket = admission.reserve();
			PresentationRequest request;
			try {
				request = vc.startPresentation(PresentationProfile.STUDENT_SIGN_IN, SIGN_IN_PURPOSE);
			} catch (VcPlatformException e) {
				log.warn("event=signin_start_unavailable requestId={}", RequestIdFilter.current());
				throw new SignInUnavailableException(HttpStatus.SERVICE_UNAVAILABLE, 5);
			}
			admission.started(ticket, request.expiresAt());
			session.setAttribute(PENDING_REQUEST, request.requestId());
			session.setAttribute(PENDING_PRESENTATION, request);
			return request;
		}
	}

	/**
	 * Empty while the wallet has not answered. Any final result other than VALID throws
	 * SignInRefusedException before a user or authenticated session is touched.
	 */
	public Optional<SignedIn> completeSignIn(String requestId, HttpServletRequest req, HttpServletResponse res) {
		HttpSession session = req.getSession(false);
		if (session == null || !requestId.equals(session.getAttribute(PENDING_REQUEST))) {
			// Only the browser that started a request can complete it, so a requestId seen in
			// someone else's QR code cannot be used to take over their sign-in.
			throw refuse(RefusalReason.INVALID, "REQUEST_NOT_BOUND", null);
		}

		PresentationResult result = vc.fetchResult(requestId);
		if (result.status() == PresentationStatus.PENDING) {
			return Optional.empty();
		}
		if (!result.isValid()) {
			// A competing poll must not invalidate the winning instance's browser session.
			HttpSession refusedSession = "REQUEST_NOT_FOUND".equals(result.reasonCode()) ? null : session;
			throw refuse(RefusalReason.from(result.status()), result.reasonCode(), refusedSession);
		}

		String studentId = result.claims().studentId();
		if (studentId == null || studentId.isBlank()) {
			// VALID but the student ID was not disclosed: nothing to build an account on.
			throw refuse(RefusalReason.UNVERIFIABLE, "STUDENT_ID_MISSING", session);
		}

		UserService.Account account = users.findOrCreateAccount(studentId);
		if (!account.active()) {
			// A suspended account gets no session and no new verification record.
			throw refuse(RefusalReason.ACCOUNT_SUSPENDED, "ACCOUNT_SUSPENDED", session);
		}
		Set<RoleName> roles = users.rolesOf(account.userId()).orElseThrow();
		Instant verifiedAt = users.recordSignInVerification(account.userId());
		session.removeAttribute(PENDING_REQUEST);
		session.removeAttribute(PENDING_PRESENTATION);
		Authentication auth = establishSession(new SessionUser(account.userId()), roles, req, res);
		return Optional.of(new SignedIn(auth, account.created(), account.studentId(), verifiedAt));
	}

	/** Ends the pre-auth session so a refusal leaves no session behind. */
	private SignInRefusedException refuse(RefusalReason reason, String vcCode, HttpSession session) {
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
