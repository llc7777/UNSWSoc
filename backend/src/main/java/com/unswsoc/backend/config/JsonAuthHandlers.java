package com.unswsoc.backend.config;

import com.unswsoc.backend.dto.ApiError;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.security.web.csrf.CsrfException;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Global JSON handler for 401 and 403. Also covers CSRF failures (403). Every 403 is logged. */
@Component
public class JsonAuthHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

	private static final Logger log = LoggerFactory.getLogger(JsonAuthHandlers.class);

	private final ObjectMapper mapper;

	public JsonAuthHandlers(ObjectMapper mapper) {
		this.mapper = mapper;
	}

	@Override
	public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException e)
			throws IOException {
		// The browser sent a session cookie the server no longer knows: it timed out (or was signed out).
		// That is a different message from never having signed in (Storyboard 6).
		if (req.getAttribute(RoleRefreshFilter.SUSPENDED) != null) {
			write(res, ApiError.of(401, "ACCOUNT_SUSPENDED", "This account has been suspended. Contact an administrator."));
			return;
		}
		boolean expired = req.getRequestedSessionId() != null && !req.isRequestedSessionIdValid();
		write(res, expired
				? ApiError.of(401, "SESSION_EXPIRED", "Your session has expired. Sign in again to continue.")
				: ApiError.of(401, "UNAUTHENTICATED", "Sign in required"));
	}

	@Override
	public void handle(HttpServletRequest req, HttpServletResponse res, AccessDeniedException e)
			throws IOException {
		ApiError body;
		String reason;
		if (e instanceof CsrfException) {
			reason = "csrf";
			body = ApiError.of(403, "CSRF_INVALID", "Your session could not be verified. Refresh the page and try again.");
		} else if (e instanceof NotSocietyExecutiveException) {
			reason = "not_society_executive";
			body = ApiError.of(403, "NOT_SOCIETY_EXECUTIVE",
					"You are not an executive of this society. Nothing was changed.");
		} else {
			reason = "role";
			body = ApiError.of(403, "FORBIDDEN", "Your role cannot perform this action. Nothing was changed.");
		}
		logDenied(req, reason);
		write(res, body);
	}

	// Who tried what, with their role, but no name, student number or request body (Storyboard 6).
	private void logDenied(HttpServletRequest req, String reason) {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		String user = "anonymous";
		List<String> roles = List.of();
		if (auth != null && auth.getPrincipal() instanceof SessionUser signedIn) {
			user = signedIn.userId().toString();
			roles = RoleAuthorities.namesOf(auth.getAuthorities());
		}
		log.warn("event=access_denied reason={} method={} path={} userId={} roles={} requestId={}",
				reason, req.getMethod(), req.getRequestURI(), user, roles, RequestIdFilter.current());
	}

	private void write(HttpServletResponse res, ApiError body) throws IOException {
		res.setStatus(body.status());
		res.setContentType(MediaType.APPLICATION_JSON_VALUE);
		mapper.writeValue(res.getOutputStream(), body);
	}
}
