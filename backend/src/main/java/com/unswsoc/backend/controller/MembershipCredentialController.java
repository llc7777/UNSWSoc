package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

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

@Tag(name = "Membership credentials", description = "Owner-only wallet delivery and status of queued membership credentials.")
@RestController
@RequestMapping("/me/membership-credentials")
public class MembershipCredentialController {
	private final MembershipCredentialService credentials;

	public MembershipCredentialController(MembershipCredentialService credentials) {
		this.credentials = credentials;
	}

	@GetMapping
	@Operation(summary = "List my membership credential deliveries",
			description = "Returns only the caller's issuance jobs and latest delivery state. Wallet handoffs are private and the response must "
					+ "not be cached.")
	public ResponseEntity<List<Status>> list(Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.list(owner(auth), wallet(req)));
	}

	@PostMapping("/{id}/offer")
	@Operation(summary = "Start or resume my membership credential offer",
			description = "Requires the receiving wallet bound at sign-in and a currently eligible membership. Reuses an existing attempt; an "
					+ "expired attempt may be replaced. Delivery state is reported in the response body.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The issuance job is missing or belongs to another account."),
				@ApiResponse(responseCode = "409", description = "The wallet binding or membership is no longer eligible for this offer."),
				@ApiResponse(responseCode = "503", description = "The membership issuer is not configured.")
			})
	public ResponseEntity<Status> start(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.start(owner(auth), id, wallet(req)));
	}

	@PostMapping("/{id}/refresh")
	@Operation(summary = "Refresh my membership credential delivery status",
			description = "Polls the existing offer without creating a new issuance operation. Pending, issued and uncertain delivery states "
					+ "are represented in the response body.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The issuance job is missing or belongs to another account."),
				@ApiResponse(responseCode = "409", description = "The configured issuer mode no longer matches the existing attempt."),
				@ApiResponse(responseCode = "503", description = "The issuer status cannot currently be read.")
			})
	public ResponseEntity<Status> refresh(@PathVariable UUID id, Authentication auth, HttpServletRequest req) {
		return privateResponse(credentials.status(owner(auth), id, wallet(req), true));
	}

	@PostMapping("/{id}/simulate-receipt")
	@Operation(summary = "Simulate receipt of my membership credential",
			description = "Available only with the simulated issuer. Completes the caller's offered simulated delivery; this does not produce a "
					+ "live UNSW credential.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "Simulation is disabled, or the issuance job is missing or belongs to another account."),
				@ApiResponse(responseCode = "409", description = "The membership is no longer eligible or no live simulated offer can be completed.")
			})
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
