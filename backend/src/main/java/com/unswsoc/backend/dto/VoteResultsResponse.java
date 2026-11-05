package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * Counts only: never which member chose which option (H18CBANANA-28). The eligible count, turnout and when
 * the count was taken are null for a vote that closed before counts were saved.
 */
public record VoteResultsResponse(
		UUID voteId,
		String title,
		Instant closesAt,
		boolean closed,
		long totalBallots,
		Long eligibleVoters,
		Double turnout,
		Instant eligibleCountedAt,
		List<OptionResult> options) {

	public record OptionResult(UUID optionId, String label, int position, long votes) {}
}
