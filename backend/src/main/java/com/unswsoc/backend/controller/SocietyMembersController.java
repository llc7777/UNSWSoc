package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.MemberResponse;
import com.unswsoc.backend.dto.RevokeMembershipRequest;
import com.unswsoc.backend.service.MembershipReviewService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Society members", description = "Society-scoped executive membership management.")
@RestController
public class SocietyMembersController {

	private final MembershipReviewService reviews;

	public SocietyMembersController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping("/societies/{societyId}/members")
	@Operation(summary = "List a society's members",
			description = "Only this society's executives; memberships are sorted newest first.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Requested data returned.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "403", description = "Only this society's executives may read its member list.")
			})
	public List<MemberResponse> members(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return reviews.members(userId, societyId).stream().map(MemberResponse::from).toList();
	}

	@PostMapping("/societies/{societyId}/members/{membershipId}/revoke")
	@Operation(summary = "Revoke a society membership",
			description = "Only this society's executives; a nonblank reason is required. Any executive assignment held by the revoked member "
					+ "is also removed.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or membership does not exist in this society."),
				@ApiResponse(responseCode = "409", description = "The membership is already revoked, or revocation would remove the last president."),
				@ApiResponse(responseCode = "422", description = "An executive cannot revoke their own membership.")
			})
	public MemberResponse revoke(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID membershipId,
			@Valid @RequestBody RevokeMembershipRequest body) {
		return MemberResponse.from(reviews.revoke(userId, societyId, membershipId, body.reason()));
	}
}
