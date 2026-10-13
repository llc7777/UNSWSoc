package com.unswsoc.backend.controller;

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

@RestController
@RequestMapping("/societies/{societyId}/applications")
public class MembershipReviewController {

	private final MembershipReviewService reviews;

	public MembershipReviewController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping
	@Operation(summary = "List the society's pending membership applications, oldest first (executives only)")
	public List<PendingApplicationResponse> pending(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return reviews.pendingApplications(userId, societyId).stream().map(PendingApplicationResponse::from).toList();
	}

	@PostMapping("/{applicationId}/approve")
	@Operation(summary = "Approve a pending application, giving the applicant a membership for one term")
	public MembershipResponse approve(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID applicationId) {
		return MembershipResponse.from(reviews.approve(userId, societyId, applicationId));
	}

	@PostMapping("/{applicationId}/reject")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Reject a pending application")
	public void reject(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID applicationId) {
		reviews.reject(userId, societyId, applicationId);
	}
}
