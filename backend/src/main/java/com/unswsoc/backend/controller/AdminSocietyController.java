package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.RejectSocietyRequest;
import com.unswsoc.backend.dto.SocietyResponse;
import com.unswsoc.backend.dto.SuspendSocietyRequest;
import com.unswsoc.backend.service.SocietyService;
import com.unswsoc.backend.service.SocietySuspensionService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Society administration", description = "Portal administrator review, suspension and reactivation.")
@RestController
@RequestMapping("/admin/societies")
public class AdminSocietyController {

	private final SocietyService societies;
	private final SocietySuspensionService suspensions;

	public AdminSocietyController(SocietyService societies, SocietySuspensionService suspensions) {
		this.societies = societies;
		this.suspensions = suspensions;
	}

	@GetMapping
	@Operation(summary = "List approved and suspended societies",
			description = "Portal administrators only; sorted by society name.")
	public List<SocietyResponse> manageable(@AuthenticationPrincipal(expression = "userId()") UUID adminId) {
		return suspensions.manageable(adminId).stream().map(SocietyResponse::from).toList();
	}

	@GetMapping("/pending")
	@Operation(summary = "List pending society requests",
			description = "Portal administrators only; sorted oldest first.")
	public List<SocietyResponse> pending(@AuthenticationPrincipal(expression = "userId()") UUID adminId) {
		return societies.pending(adminId).stream().map(SocietyResponse::from).toList();
	}

	@PostMapping("/{societyId}/approve")
	@Operation(summary = "Approve a pending society request",
			description = "Portal administrators only. Approval also provisions the requester's founder membership and executive role.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "The society request has already been reviewed.")
			})
	public SocietyResponse approve(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId, @PathVariable UUID societyId) {
		return SocietyResponse.from(societies.approve(adminId, societyId));
	}

	@PostMapping("/{societyId}/reject")
	@Operation(summary = "Reject a pending society request",
			description = "Portal administrators only; a nonblank rejection reason is required.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "The society request has already been reviewed.")
			})
	public SocietyResponse reject(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId,
			@PathVariable UUID societyId,
			@Valid @RequestBody RejectSocietyRequest body) {
		return SocietyResponse.from(societies.reject(adminId, societyId, body.reason()));
	}

	@PostMapping("/{societyId}/suspend")
	@Operation(summary = "Suspend an approved society",
			description = "Portal administrators only. A reason is required and is visible to the society's executives.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "Only an approved society can be suspended.")
			})
	public SocietyResponse suspend(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId,
			@PathVariable UUID societyId,
			@Valid @RequestBody SuspendSocietyRequest body) {
		return SocietyResponse.from(suspensions.suspend(adminId, societyId, body.reason()));
	}

	@PostMapping("/{societyId}/reactivate")
	@Operation(summary = "Reactivate a suspended society",
			description = "Portal administrators only.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "Only a suspended society can be reactivated.")
			})
	public SocietyResponse reactivate(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId, @PathVariable UUID societyId) {
		return SocietyResponse.from(suspensions.reactivate(adminId, societyId));
	}
}
