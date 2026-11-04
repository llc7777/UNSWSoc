package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** A ballot without a fresh wallet proof of membership for this vote (H18CBANANA-27). */
@ResponseStatus(HttpStatus.PRECONDITION_REQUIRED)
public class VotingProofRequiredException extends RuntimeException {

	public VotingProofRequiredException(UUID voteId) {
		super("Show your membership credential before voting in vote " + voteId);
	}
}
