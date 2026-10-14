package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class AlreadyMemberException extends RuntimeException {

	public AlreadyMemberException(UUID societyId) {
		super("You are already an active member of society " + societyId);
	}
}