package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.service.MembershipReviewService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Executive societies", description = "The signed-in executive's own society management overview.")
@RestController
public class ExecutiveSocietyController {

	private final MembershipReviewService reviews;

	public ExecutiveSocietyController(MembershipReviewService reviews) {
		this.reviews = reviews;
	}

	@GetMapping("/executive/societies")
	@Operation(summary = "List my executive societies",
			description = "Returns only societies assigned to the caller, with pending application counts, society status "
					+ "and any suspension reason.")
	public List<ExecutiveSocietyResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return reviews.executiveSocieties(userId);
	}
}
