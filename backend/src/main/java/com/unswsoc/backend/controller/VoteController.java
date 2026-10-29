package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.service.VoteService;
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
@RequestMapping("/societies/{societyId}/votes")
public class VoteController {

	private final VoteService votes;

	public VoteController(VoteService votes) {
		this.votes = votes;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Create a vote for the society's members (executives only)")
	public VoteResponse create(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@Valid @RequestBody CreateVoteRequest body) {
		return votes.create(userId, societyId, body);
	}

	@GetMapping
	@Operation(summary = "List the society's votes, newest first")
	public List<VoteResponse> list(@PathVariable UUID societyId) {
		return votes.list(societyId);
	}
}
