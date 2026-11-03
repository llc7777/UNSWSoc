package com.unswsoc.backend.dto;

import com.unswsoc.backend.config.RoleAuthorities;
import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;

/**
 * What the frontend needs for guards, nav and the profile menu: who the user is, the role names they hold
 * right now (STUDENT, EXECUTIVE, ADMIN), and how long an idle session lasts. Society memberships are added
 * by their own stories.
 */
public record MeResponse(UUID userId, String displayName, boolean displayNameRequired, List<String> roles,
		long sessionTimeoutSeconds) {

	public static MeResponse of(Authentication authentication, String displayName, HttpServletRequest request) {
		SessionUser user = (SessionUser) authentication.getPrincipal();
		HttpSession session = request.getSession(false);
		// The container's own idle limit (server.servlet.session.timeout), so this never disagrees with it
		long timeout = session == null ? 0 : session.getMaxInactiveInterval();
		// Still the sign-in placeholder, so the frontend asks for a name before anything else (H18CBANANA-53)
		boolean required = User.PLACEHOLDER_DISPLAY_NAME.equals(displayName);
		return new MeResponse(user.userId(), displayName, required,
				RoleAuthorities.namesOf(authentication.getAuthorities()), timeout);
	}
}
