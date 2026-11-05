package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class VoteResultsNotReadyException extends RuntimeException {

	public VoteResultsNotReadyException(UUID voteId) {
		super("Results for vote " + voteId + " are available once it closes");
	}
}
