package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** The executive change would break a rule: not an active member, already an executive, or the last president. */
@ResponseStatus(HttpStatus.CONFLICT)
public class ExecutiveRoleConflictException extends RuntimeException {

	public ExecutiveRoleConflictException(String message) {
		super(message);
	}
}
