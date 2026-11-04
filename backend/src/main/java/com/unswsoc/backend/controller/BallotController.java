package com.unswsoc.backend.controller;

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

@RestController
@RequestMapping("/societies/{societyId}/votes/{voteId}")
public class BallotController {

	private final BallotService ballots;

	public BallotController(BallotService ballots) {
		this.ballots = ballots;
	}

	@PostMapping("/ballots")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Cast the signed-in member's ballot in an open vote")
	public MyBallotResponse cast(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId, @Valid @RequestBody CastBallotRequest body) {
		return ballots.cast(userId, societyId, voteId, body.optionId());
	}

	@GetMapping("/ballot")
	@Operation(summary = "Whether the signed-in member has voted in this vote")
	public MyBallotResponse mine(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID voteId) {
		return ballots.mine(userId, societyId, voteId);
	}
}
