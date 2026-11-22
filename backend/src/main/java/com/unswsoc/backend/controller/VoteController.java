package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.UpdateVoteRequest;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.service.VoteService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Votes", description = "Society votes and executive management of ballot options and eligibility dates.")
@RestController
@RequestMapping("/societies/{societyId}/votes")
public class VoteController {

	private final VoteService votes;

	public VoteController(VoteService votes) {
		this.votes = votes;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a society vote",
			description = "Only this society's executives. Requires an approved society, distinct options, a future closing time after opening, "
					+ "and an eligibility cut-off no later than opening.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Vote created.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "The society is not approved for new votes.")
			})
	public VoteResponse create(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@Valid @RequestBody CreateVoteRequest body) {
		return votes.create(userId, societyId, body);
	}

	@PutMapping("/{voteId}")
	@Operation(summary = "Replace a vote before the first ballot",
			description = "Only this society's executives. Replaces the question, options and dates while no ballot has been cast.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or vote does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The society is not approved or the vote already has ballots.")
			})
	public VoteResponse update(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID voteId,
			@Valid @RequestBody UpdateVoteRequest body) {
		return votes.update(userId, societyId, voteId, body);
	}

	@GetMapping
	@Operation(summary = "List a society's votes",
			description = "Only current members or executives assigned to this society; votes are sorted newest first.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "403", description = "Only current members or this society's executives may read its votes.")
			})
	public List<VoteResponse> list(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return votes.list(userId, societyId);
	}
}
