package com.unswsoc.backend.membership;

import java.util.List;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Executive review of membership applications. The caller's user ID is read from the session
 * principal's userId() (SessionUser from H18CBANANA-6).
 */
@RestController
@RequestMapping("/societies/{societyId}/applications")
public class MembershipReviewController {

	private final MembershipReviewService reviews;

	public MembershipReviewController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping
	public List<PendingApplicationResponse> pending(
			@AuthenticationPrincipal(expression = "userId()") Long userId, @PathVariable Long societyId) {
		return reviews.pendingApplications(userId, societyId).stream()
				.map(PendingApplicationResponse::from)
				.toList();
	}

	@PostMapping("/{applicationId}/approve")
	public MembershipResponse approve(
			@AuthenticationPrincipal(expression = "userId()") Long userId,
			@PathVariable Long societyId,
			@PathVariable Long applicationId) {
		return MembershipResponse.from(reviews.approve(userId, societyId, applicationId));
	}

	@PostMapping("/{applicationId}/reject")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	public void reject(
			@AuthenticationPrincipal(expression = "userId()") Long userId,
			@PathVariable Long societyId,
			@PathVariable Long applicationId) {
		reviews.reject(userId, societyId, applicationId);
	}

	/** Another executive decided the same application first. */
	@ExceptionHandler(OptimisticLockingFailureException.class)
	@ResponseStatus(HttpStatus.CONFLICT)
	void decidedConcurrently() {}
}
