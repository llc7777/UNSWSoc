package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class AlreadyVotedException extends RuntimeException {

	public AlreadyVotedException(UUID voteId) {
		super("You have already voted in vote " + voteId);
	}
}
