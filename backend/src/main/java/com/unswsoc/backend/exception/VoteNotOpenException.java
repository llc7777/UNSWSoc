package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class VoteNotOpenException extends RuntimeException {

	public VoteNotOpenException(UUID voteId) {
		super("Vote " + voteId + " is not open for ballots");
	}
}
