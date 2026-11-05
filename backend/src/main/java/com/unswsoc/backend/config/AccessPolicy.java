package com.unswsoc.backend.config;

import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import java.util.UUID;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

/**
 * Role checks for method security. Use on a controller method:
 *
 * <pre>
 * &#64;PreAuthorize("hasRole('ADMIN')")                          // portal admin only
 * &#64;PreAuthorize("@access.requireExecutiveOf(#societyId)")      // executive of that society only
 * </pre>
 *
 * A URL under /admin/** or /executive/** is also checked in SecurityConfig, so a forgotten
 * annotation there still fails closed. Anything else needs a signed-in user at minimum.
 */
@Component("access")
public class AccessPolicy {

	private final RoleAssignmentRepository assignments;

	public AccessPolicy(RoleAssignmentRepository assignments) {
		this.assignments = assignments;
	}

	/** True only for an executive of this specific society, not for executives of other societies. */
	public boolean isExecutiveOf(UUID societyId) {
		Authentication auth = SecurityContextHolder.getContext().getAuthentication();
		return auth != null
				&& auth.getPrincipal() instanceof SessionUser user
				&& isExecutiveOf(user.userId(), societyId);
	}

	/**
	 * The same check for an explicit user, for services that are handed the caller's id. This is the one place the
	 * "executive of this society" predicate is written; the current assignment is read each time.
	 */
	public boolean isExecutiveOf(UUID userId, UUID societyId) {
		return userId != null
				&& societyId != null
				&& assignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId);
	}

	/**
	 * Same check, but the 403 says "not an executive of this society" (Storyboard 5) instead of the
	 * general role message. Use this one on society-scoped endpoints.
	 */
	public boolean requireExecutiveOf(UUID societyId) {
		if (!isExecutiveOf(societyId)) {
			throw new NotSocietyExecutiveException();
		}
		return true;
	}

	/** {@link #requireExecutiveOf(UUID)} for an explicit user. */
	public boolean requireExecutiveOf(UUID userId, UUID societyId) {
		if (!isExecutiveOf(userId, societyId)) {
			throw new NotSocietyExecutiveException();
		}
		return true;
	}
}
