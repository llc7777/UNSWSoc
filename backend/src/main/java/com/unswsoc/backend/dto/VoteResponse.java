package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;

public record VoteResponse(
		UUID voteId,
		UUID societyId,
		String title,
		String description,
		Instant opensAt,
		Instant closesAt,
		Instant eligibilityCutoff,
		VoteStatus status,
		List<VoteOptionResponse> options,
		long ballotCount) {

	public static VoteResponse from(Vote vote, List<VoteOption> options, long ballotCount) {
		return new VoteResponse(vote.getId(), vote.getSociety().getId(), vote.getTitle(), vote.getDescription(),
				vote.getOpensAt(), vote.getClosesAt(), vote.getEligibilityCutoff(), vote.getStatus(),
				options.stream().map(VoteOptionResponse::from).toList(), ballotCount);
	}
}
