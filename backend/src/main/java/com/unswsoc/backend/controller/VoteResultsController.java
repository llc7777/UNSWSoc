package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.UUID;

import com.unswsoc.backend.dto.VoteResultsResponse;
import com.unswsoc.backend.service.VoteResultsService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Vote results", description = "Closed-vote aggregate counts and turnout; individual choices are never returned.")
@RestController
public class VoteResultsController {

	private final VoteResultsService results;

	public VoteResultsController(VoteResultsService results) {
		this.results = results;
	}

	@GetMapping("/societies/{societyId}/votes/{voteId}/results")
	@Operation(summary = "Read a closed vote's results",
			description = "Only current members or this society's executives. Results are withheld from everyone, including executives, until "
					+ "the vote closes. Historical eligible counts and turnout may be null when the original population cannot be "
					+ "established.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or vote does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The vote has not closed or its completed result snapshot is not ready."),
				@ApiResponse(responseCode = "403", description = "Only current members or this society's executives may read its results.")
			})
	public VoteResultsResponse results(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId) {
		return results.results(userId, societyId, voteId);
	}
}
