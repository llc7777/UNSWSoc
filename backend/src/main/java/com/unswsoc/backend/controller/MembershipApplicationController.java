package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.ApplicationResponse;
import com.unswsoc.backend.dto.MyMembershipResponse;
import com.unswsoc.backend.service.MembershipApplicationService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class MembershipApplicationController {

	private final MembershipApplicationService applications;

	public MembershipApplicationController(MembershipApplicationService applications) {
		this.applications = applications;
	}

	@PostMapping("/societies/{societyId}/applications")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Apply to join an approved society as the signed-in student")
	public ApplicationResponse apply(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return applications.apply(userId, societyId);
	}

	@GetMapping("/me/applications")
	@Operation(summary = "List the signed-in student's applications, newest first")
	public List<ApplicationResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return applications.mine(userId);
	}

	@GetMapping("/me/memberships")
	@Operation(summary = "List the signed-in student's memberships with their current status")
	public List<MyMembershipResponse> memberships(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return applications.memberships(userId);
	}
}