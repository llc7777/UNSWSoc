package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.service.MembershipReviewService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class ExecutiveSocietyController {

	private final MembershipReviewService reviews;

	public ExecutiveSocietyController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping("/executive/societies")
	@Operation(summary = "List the societies the signed-in user is an executive of, with pending application counts")
	public List<ExecutiveSocietyResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return reviews.executiveSocieties(userId);
	}
}
