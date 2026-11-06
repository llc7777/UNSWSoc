package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.UUID;

import com.unswsoc.backend.dto.CastBallotRequest;
import com.unswsoc.backend.dto.MyBallotResponse;
import com.unswsoc.backend.service.BallotService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Ballots", description = "Wallet-gated member voting and the caller's own participation status.")
@RestController
@RequestMapping("/societies/{societyId}/votes/{voteId}")
public class BallotController {

	private final BallotService ballots;

	public BallotController(BallotService ballots) {
		this.ballots = ballots;
	}

	@PostMapping("/ballots")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Cast my ballot in an open vote",
			description = "Requires a current eligible membership, an approved society and a successful wallet proof for this vote. Only one "
					+ "ballot per member is accepted. The receipt confirms participation without returning the selected option; castAt is "
					+ "null.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Ballot and participation recorded atomically.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or vote does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The vote is not open, the society is not approved, or the caller has already voted."),
				@ApiResponse(responseCode = "428", description = "A current successful wallet membership proof is required before casting.")
			})
	public MyBallotResponse cast(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId, @Valid @RequestBody CastBallotRequest body) {
		return ballots.cast(userId, societyId, voteId, body.optionId());
	}

	@GetMapping("/ballot")
	@Operation(summary = "Check whether I have voted",
			description = "Only current members or this society's executives. Returns only the caller's participation status; it does not "
					+ "reveal their chosen option or a cast timestamp.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or vote does not exist in the requested scope."),
				@ApiResponse(responseCode = "403", description = "Only current members or this society's executives may inspect their participation.")
			})
	public MyBallotResponse mine(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId) {
		return ballots.mine(userId, societyId, voteId);
	}
}
