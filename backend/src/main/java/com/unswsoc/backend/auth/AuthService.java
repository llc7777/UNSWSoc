package com.unswsoc.backend.auth;

import com.unswsoc.backend.common.RequestIdFilter;
import com.unswsoc.backend.credential.CredentialService;
import com.unswsoc.backend.credential.VerificationOutcome;
import com.unswsoc.backend.credential.VerificationStatus;
import com.unswsoc.backend.user.User;
import com.unswsoc.backend.user.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.context.SecurityContextHolderStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Service;

/** User authentication and session management (AuthService in the backend architecture). */
@Service
public class AuthService {

	private static final Logger log = LoggerFactory.getLogger(AuthService.class);

	private final CredentialService credentials;
	private final UserService users;
	private final SecurityContextRepository contextRepository;
	private final SecurityContextHolderStrategy holder = SecurityContextHolder.getContextHolderStrategy();

	public AuthService(CredentialService credentials, UserService users, SecurityContextRepository contextRepository) {
		this.credentials = credentials;
		this.users = users;
		this.contextRepository = contextRepository;
	}

	public SessionUser signIn(String presentation, HttpServletRequest req, HttpServletResponse res) {
		VerificationOutcome outcome = verify(presentation);

		if (!outcome.isValid()) {
			RefusalReason reason = RefusalReason.from(outcome.status());
			// Reason and request ID only (Storyboard 2). Never log the outcome or claims.
			log.warn("event=signin_refused reason={} requestId={}", reason.code(), RequestIdFilter.current());
			throw new SignInRefusedException(reason); // before any user or session is touched
		}

		User user = users.findOrCreate(outcome.claims());
		SessionUser principal = new SessionUser(user.getId(), user.getGlobalRole());
		establishSession(principal, req, res);
		return principal;
	}

	/** Fails closed: a verifier error or missing outcome is a refusal, not a 500. */
	private VerificationOutcome verify(String presentation) {
		try {
			VerificationOutcome outcome = credentials.verify(presentation);
			if (outcome != null && outcome.status() != null) {
				return outcome;
			}
		} catch (RuntimeException e) {
			// Exception messages may echo the presentation, so only the type is logged.
			log.warn("Credential verifier failed: {}", e.getClass().getSimpleName());
		}
		return new VerificationOutcome(VerificationStatus.UNVERIFIABLE, null);
	}

	private void establishSession(SessionUser principal, HttpServletRequest req, HttpServletResponse res) {
		// Rotate any pre-auth session ID to block fixation.
		if (req.getSession(false) != null) {
			req.changeSessionId();
		}
		var auth = UsernamePasswordAuthenticationToken.authenticated(
				principal, null, List.of(new SimpleGrantedAuthority("ROLE_" + principal.globalRole().name())));
		var context = holder.createEmptyContext();
		context.setAuthentication(auth);
		holder.setContext(context);
		contextRepository.saveContext(context, req, res); // creates the session
	}
}
