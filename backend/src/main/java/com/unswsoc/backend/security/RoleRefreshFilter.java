package com.unswsoc.backend.security;

import com.unswsoc.backend.auth.SessionUser;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.user.UserService;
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
 * whose account no longer exists is ended, so no endpoint keeps accepting it.
 */
public class RoleRefreshFilter extends OncePerRequestFilter {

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
			Optional<Set<RoleName>> roles = users.rolesOf(signedIn.userId());
			if (roles.isPresent()) {
				context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
						signedIn, null, RoleAuthorities.of(roles.get())));
			} else {
				SecurityContextHolder.clearContext();
				HttpSession session = request.getSession(false);
				if (session != null) {
					session.invalidate();
				}
			}
		}
		chain.doFilter(request, response);
	}
}
