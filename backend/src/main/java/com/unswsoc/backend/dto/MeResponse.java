package com.unswsoc.backend.dto;

import com.unswsoc.backend.config.RoleAuthorities;
import com.unswsoc.backend.config.SessionUser;
import java.util.List;
import java.util.UUID;
import org.springframework.security.core.Authentication;

/**
 * What the frontend needs to build guards and nav: the role names the user holds right now
 * (STUDENT, EXECUTIVE, ADMIN). Society memberships are added by H18CBANANA-6.
 */
public record MeResponse(UUID userId, List<String> roles) {

	public static MeResponse from(Authentication authentication) {
		SessionUser user = (SessionUser) authentication.getPrincipal();
		return new MeResponse(user.userId(), RoleAuthorities.namesOf(authentication.getAuthorities()));
	}
}
