package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class VoteLockedException extends RuntimeException {

	public VoteLockedException(UUID voteId) {
		super("Vote " + voteId + " already has ballots, so it can't be changed");
	}
}
