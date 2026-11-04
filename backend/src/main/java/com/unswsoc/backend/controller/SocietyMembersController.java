package com.unswsoc.backend.controller;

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

@RestController
public class SocietyMembersController {

	private final MembershipReviewService reviews;

	public SocietyMembersController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping("/societies/{societyId}/members")
	@Operation(summary = "List the society's members, newest first (executives only)")
	public List<MemberResponse> members(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return reviews.members(userId, societyId).stream().map(MemberResponse::from).toList();
	}

	@PostMapping("/societies/{societyId}/members/{membershipId}/revoke")
	@Operation(summary = "Revoke a member's membership with a reason (executives only)")
	public MemberResponse revoke(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID membershipId,
			@Valid @RequestBody RevokeMembershipRequest body) {
		return MemberResponse.from(reviews.revoke(userId, societyId, membershipId, body.reason()));
	}
}
