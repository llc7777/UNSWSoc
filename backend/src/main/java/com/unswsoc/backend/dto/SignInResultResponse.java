package com.unswsoc.backend.dto;

import com.unswsoc.backend.config.RoleAuthorities;
import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.service.AuthService;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 200 from POST /auth/signin/result. firstSignIn is true only for the sign-in that created the account,
 * so the frontend can show what was stored (H18CBANANA-4). studentId is the user's exact student identifier, the one
 * claim the account keeps; it goes to their browser only and is never logged. verifiedAt is when this
 * sign-in's verification was saved to credential_verification_results.
 */
public record SignInResultResponse(
		UUID userId, List<String> roles, boolean firstSignIn, String studentId, Instant verifiedAt) {

	public static SignInResultResponse from(AuthService.SignedIn signedIn) {
		SessionUser user = (SessionUser) signedIn.authentication().getPrincipal();
		return new SignInResultResponse(user.userId(),
				RoleAuthorities.namesOf(signedIn.authentication().getAuthorities()),
				signedIn.firstSignIn(), signedIn.studentId(), signedIn.verifiedAt());
	}
}
