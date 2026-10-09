package com.unswsoc.backend.auth;

import com.unswsoc.backend.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** POST /auth/logout is handled by Spring Security's LogoutFilter (see SecurityConfig). */
@RestController
@RequestMapping("/auth")
public class AuthController {

	private final AuthService auth;
	private final UserRepository users;

	public AuthController(AuthService auth, UserRepository users) {
		this.auth = auth;
		this.users = users;
	}

	@PostMapping("/signin")
	public MeResponse signIn(@Valid @RequestBody SignInRequest body, HttpServletRequest req, HttpServletResponse res) {
		return me(auth.signIn(body.presentation(), req, res));
	}

	/** No body. CsrfCookieFilter writes the XSRF-TOKEN cookie on the way out. */
	@GetMapping("/csrf")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void csrf() {}

	@GetMapping("/me")
	public MeResponse me(@AuthenticationPrincipal SessionUser principal) {
		var user = users.findById(principal.userId()).orElseThrow();
		return new MeResponse(user.getId(), user.getDisplayName(), user.getGlobalRole());
	}
}
