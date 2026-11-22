package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.MembershipResponse;
import com.unswsoc.backend.dto.PendingApplicationResponse;
import com.unswsoc.backend.service.MembershipReviewService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Membership review", description = "Society executives review applications within their assigned society.")
@RestController
@RequestMapping("/societies/{societyId}/applications")
public class MembershipReviewController {

	private final MembershipReviewService reviews;

	public MembershipReviewController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping
	@Operation(summary = "List pending membership applications",
			description = "Only this society's executives; applications are sorted oldest first.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Requested data returned.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "403", description = "Only this society's executives may review its pending applications.")
			})
	public List<PendingApplicationResponse> pending(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return reviews.pendingApplications(userId, societyId).stream().map(PendingApplicationResponse::from).toList();
	}

	@PostMapping("/{applicationId}/approve")
	@Operation(summary = "Approve a pending membership application",
			description = "Only this society's executives. Creates or renews a membership through the end of the Sydney calendar year and "
					+ "queues issuance intent; approval does not synchronously issue a credential.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or application does not exist in this society."),
				@ApiResponse(responseCode = "409", description = "The application has already been decided.")
			})
	public MembershipResponse approve(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID applicationId) {
		return MembershipResponse.from(reviews.approve(userId, societyId, applicationId));
	}

	@PostMapping("/{applicationId}/reject")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Reject a pending membership application",
			description = "Only this society's executives. The application is retained as rejected; no membership is created.",
			responses = {
				@ApiResponse(responseCode = "204", description = "Application rejected.",
						content = @Content),
				@ApiResponse(responseCode = "404", description = "The application does not exist in this society."),
				@ApiResponse(responseCode = "409", description = "The application has already been decided.")
			})
	public void reject(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID applicationId) {
		reviews.reject(userId, societyId, applicationId);
	}
}
