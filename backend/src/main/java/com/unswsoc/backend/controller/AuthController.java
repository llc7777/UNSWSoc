package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.dto.MeResponse;
import com.unswsoc.backend.dto.SignInRequest;
import com.unswsoc.backend.dto.SignInResultResponse;
import com.unswsoc.backend.dto.SignInStartResponse;
import com.unswsoc.backend.service.AuthService;
import com.unswsoc.backend.service.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/** POST /auth/logout is handled by Spring Security's LogoutFilter (see SecurityConfig). */
@Tag(name = "Authentication", description = "Browser session sign-in, current identity and CSRF setup.")
@RestController
@RequestMapping("/auth")
public class AuthController {

	private final AuthService auth;
	private final UserService users;

	public AuthController(AuthService auth, UserService users) {
		this.auth = auth;
		this.users = users;
	}

	public record Pending(String status) {}

	@PostMapping("/signin/start")
	@Operation(summary = "Start or resume this browser's student sign-in",
			description = "Anonymous endpoint; first obtain the CSRF cookie and echo it in X-XSRF-TOKEN. Reuses this browser's live "
					+ "presentation. The wallet handoff and request identifier are short-lived; never log or share them.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "429", description = "Sign-in admission is rate limited; Retry-After gives the delay in seconds."),
				@ApiResponse(responseCode = "503", description = "Sign-in allocation or the credential provider is unavailable; retry after the Retry-After delay.")
			})
	public SignInStartResponse startSignIn(HttpServletRequest req) {
		return SignInStartResponse.from(auth.startSignIn(req));
	}

	/** 202 while the wallet has not answered (poll again), 200 when signed in, 401 when refused. */
	@PostMapping("/signin/result")
	@Operation(summary = "Poll this browser's sign-in request",
			description = "Anonymous endpoint with CSRF protection. Returns 202 while the wallet has not answered and 200 only after "
					+ "authentication succeeds. Refused, expired or another browser's request returns 401. Successful sign-in rotates the "
					+ "session and CSRF cookies; read the new CSRF cookie before the next write.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Signed in; the response describes the account and whether it was created.",
						content = @Content(mediaType = "application/json", schema = @Schema(implementation = SignInResultResponse.class))),
				@ApiResponse(responseCode = "202", description = "The wallet has not answered; poll again using the same browser session.",
						content = @Content(mediaType = "application/json", schema = @Schema(implementation = Pending.class))),
				@ApiResponse(responseCode = "401", description = "Credential verification was refused, the request expired, or it is not bound to this browser."),
				@ApiResponse(responseCode = "503", description = "The credential runtime is unavailable. Retain this browser's request and retry the same request ID after Retry-After seconds.")
			})
	public ResponseEntity<?> signInResult(
			@Valid @RequestBody SignInRequest body, HttpServletRequest req, HttpServletResponse res) {
		return auth.completeSignIn(body.requestId(), req, res)
				.<ResponseEntity<?>>map(signedIn -> ResponseEntity.ok(SignInResultResponse.from(signedIn)))
				.orElseGet(() -> ResponseEntity.accepted().body(new Pending("PENDING")));
	}

	/** No body. CsrfCookieFilter writes the XSRF-TOKEN cookie on the way out. */
	@GetMapping("/csrf")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Obtain or refresh the browser CSRF cookie",
			description = "Anonymous endpoint. Sets XSRF-TOKEN; echo its value in X-XSRF-TOKEN on state-changing API calls. There is no "
					+ "response body.",
			responses = {
				@ApiResponse(responseCode = "204", description = "CSRF cookie is available.",
						content = @Content)
			})
	public void csrf() {}

	/** Roles come from the live authentication, which RoleRefreshFilter rebuilds from the database each request. */
	@GetMapping("/me")
	@Operation(summary = "Read the current signed-in account",
			description = "Returns the current account, live roles and society-specific executive assignments from the authenticated browser "
					+ "session.")
	public MeResponse me(Authentication authentication, HttpServletRequest req) {
		SessionUser user = (SessionUser) authentication.getPrincipal();
		String displayName = users.displayNameOf(user.userId())
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
		return MeResponse.of(authentication, displayName, req);
	}
}
