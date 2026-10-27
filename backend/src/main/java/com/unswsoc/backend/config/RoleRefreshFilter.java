package com.unswsoc.backend.config;

import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.service.UserService;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.util.Optional;
import java.util.Set;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Rebuilds the signed-in user's authorities from their role assignments on every request, so a role change
 * (a demoted admin, a removed executive) applies immediately instead of when the session ends. A session
 * whose account no longer exists, or has been suspended, is ended, so no endpoint keeps accepting it.
 */
public class RoleRefreshFilter extends OncePerRequestFilter {

	/** Request attribute set when the session was ended because the account is suspended. */
	public static final String SUSPENDED = RoleRefreshFilter.class.getName() + ".suspended";

	private final UserService users;

	public RoleRefreshFilter(UserService users) {
		this.users = users;
	}

	@Override
	protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
			throws ServletException, IOException {
		SecurityContext context = SecurityContextHolder.getContext();
		Authentication current = context.getAuthentication();
		if (current != null && current.getPrincipal() instanceof SessionUser signedIn) {
			Optional<UserStatus> status = users.statusOf(signedIn.userId());
			Optional<Set<RoleName>> roles = status.isPresent() && status.get() == UserStatus.ACTIVE
					? users.rolesOf(signedIn.userId())
					: Optional.empty();
			if (roles.isPresent()) {
				context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
						signedIn, null, RoleAuthorities.of(roles.get())));
			} else {
				if (status.isPresent()) {
					request.setAttribute(SUSPENDED, true);
				}
				SecurityContextHolder.clearContext();
				HttpSession session = request.getSession(false);
				if (session != null) {
					endSession(session);
				}
			}
		}
		chain.doFilter(request, response);
	}

	/**
	 * Concurrent requests on one suspended session each get here; the first ends it and the rest find it
	 * already ended, which is the outcome they wanted, so it is not an error.
	 */
	private static void endSession(HttpSession session) {
		try {
			session.invalidate();
		} catch (IllegalStateException alreadyInvalidated) {
			// another request ended this session first
		}
	}
}
