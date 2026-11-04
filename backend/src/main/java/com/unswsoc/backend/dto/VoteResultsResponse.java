package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** Counts only: never which member chose which option (H18CBANANA-28). */
public record VoteResultsResponse(
		UUID voteId,
		String title,
		Instant closesAt,
		boolean closed,
		long totalBallots,
		long eligibleVoters,
		double turnout,
		List<OptionResult> options) {

	public record OptionResult(UUID optionId, String label, int position, long votes) {}
}
