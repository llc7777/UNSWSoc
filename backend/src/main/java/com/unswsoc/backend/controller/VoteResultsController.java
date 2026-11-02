package com.unswsoc.backend.controller;

import java.util.UUID;

import com.unswsoc.backend.dto.VoteResultsResponse;
import com.unswsoc.backend.service.VoteResultsService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class VoteResultsController {

	private final VoteResultsService results;

	public VoteResultsController(VoteResultsService results) {
		this.results = results;
	}

	@GetMapping("/societies/{societyId}/votes/{voteId}/results")
	@Operation(summary = "Vote counts per option: live for executives, after closing for members")
	public VoteResultsResponse results(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId) {
		return results.results(userId, societyId, voteId);
	}
}
