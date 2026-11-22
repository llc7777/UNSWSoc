package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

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

@Tag(name = "Membership applications", description = "Students apply to societies and inspect their own applications and memberships.")
@RestController
public class MembershipApplicationController {

	private final MembershipApplicationService applications;

	public MembershipApplicationController(MembershipApplicationService applications) {
		this.applications = applications;
	}

	@PostMapping("/societies/{societyId}/applications")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Apply to join an approved society",
			description = "Creates a pending application for the signed-in student; it does not create an active membership.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Pending membership application created.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "The student already has an active membership or a pending application for this society.")
			})
	public ApplicationResponse apply(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return applications.apply(userId, societyId);
	}

	@GetMapping("/me/applications")
	@Operation(summary = "List my membership applications",
			description = "Returns only the signed-in student's applications, newest first.")
	public List<ApplicationResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return applications.mine(userId);
	}

	@GetMapping("/me/memberships")
	@Operation(summary = "List my memberships",
			description = "Returns only the signed-in student's memberships and their effective current status.")
	public List<MyMembershipResponse> memberships(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return applications.memberships(userId);
	}
}
