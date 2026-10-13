package com.unswsoc.backend.auth;

import com.unswsoc.backend.user.UserService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.context.SecurityContextHolder;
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
				.<ResponseEntity<?>>map(principal -> ResponseEntity.ok(new MeResponse(principal.userId(), principal.globalRole())))
				.orElseGet(() -> ResponseEntity.accepted().body(new Pending("PENDING")));
	}

	/** No body. CsrfCookieFilter writes the XSRF-TOKEN cookie on the way out. */
	@GetMapping("/csrf")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void csrf() {}

	@GetMapping("/me")
	public MeResponse me(@AuthenticationPrincipal SessionUser principal, HttpServletRequest req) {
		var user = users.find(principal.userId());
		if (user.isEmpty()) {
			// A session can outlive its account (e.g. a reset demo database). Refusing once is not
			// enough: end the session so no other endpoint keeps accepting it.
			SecurityContextHolder.clearContext();
			HttpSession session = req.getSession(false);
			if (session != null) {
				session.invalidate();
			}
			throw new ResponseStatusException(HttpStatus.UNAUTHORIZED);
		}
		return new MeResponse(user.get().id(), user.get().globalRole());
	}
}
