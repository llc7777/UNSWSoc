package com.unswsoc.backend.controller;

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
	public SignInStartResponse startSignIn(HttpServletRequest req) {
		return SignInStartResponse.from(auth.startSignIn(req));
	}

	/** 202 while the wallet has not answered (poll again), 200 when signed in, 401 when refused. */
	@PostMapping("/signin/result")
	public ResponseEntity<?> signInResult(
			@Valid @RequestBody SignInRequest body, HttpServletRequest req, HttpServletResponse res) {
		return auth.completeSignIn(body.requestId(), req, res)
				.<ResponseEntity<?>>map(signedIn -> ResponseEntity.ok(SignInResultResponse.from(signedIn)))
				.orElseGet(() -> ResponseEntity.accepted().body(new Pending("PENDING")));
	}

	/** No body. CsrfCookieFilter writes the XSRF-TOKEN cookie on the way out. */
	@GetMapping("/csrf")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void csrf() {}

	/** Roles come from the live authentication, which RoleRefreshFilter rebuilds from the database each request. */
	@GetMapping("/me")
	public MeResponse me(Authentication authentication, HttpServletRequest req) {
		SessionUser user = (SessionUser) authentication.getPrincipal();
		String displayName = users.displayNameOf(user.userId())
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED));
		return MeResponse.of(authentication, displayName, req);
	}
}
