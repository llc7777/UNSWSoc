package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class ExecutiveNotFoundException extends RuntimeException {

	public ExecutiveNotFoundException(UUID assignmentId) {
		super("No executive role " + assignmentId + " in this society");
	}
}
