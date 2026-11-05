package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;
import com.unswsoc.backend.config.AuthenticatedWallet;
import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.service.MembershipCredentialService;
import com.unswsoc.backend.service.MembershipCredentialService.Status;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/me/membership-credentials")
public class MembershipCredentialController {
	private final MembershipCredentialService credentials;

	public MembershipCredentialController(MembershipCredentialService credentials) {
		this.credentials = credentials;
	}

	@GetMapping
	public ResponseEntity<List<Status>> list(Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.list(owner(auth), wallet(req)));
	}

	@PostMapping("/{id}/offer")
	public ResponseEntity<Status> start(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.start(owner(auth), id, wallet(req)));
	}

	@PostMapping("/{id}/refresh")
	public ResponseEntity<Status> refresh(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.status(owner(auth), id, wallet(req), true));
	}

	@PostMapping("/{id}/simulate-receipt")
	public ResponseEntity<Status> simulate(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.simulateReceipt(owner(auth), id, wallet(req)));
	}

	private static UUID owner(Authentication auth) {
		return ((SessionUser) auth.getPrincipal()).userId();
	}

	private static AuthenticatedWallet wallet(HttpServletRequest req) {
		var session = req.getSession(false);
		return session != null && session.getAttribute(AuthenticatedWallet.SESSION_ATTRIBUTE) instanceof AuthenticatedWallet wallet
				? wallet : null;
	}

	private static <T> ResponseEntity<T> privateResponse(T body) {
		return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
	}
}
