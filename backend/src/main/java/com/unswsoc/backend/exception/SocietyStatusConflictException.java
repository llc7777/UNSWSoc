package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** The society isn't in a state this change applies to, e.g. suspending one that isn't approved. */
@ResponseStatus(HttpStatus.CONFLICT)
public class SocietyStatusConflictException extends RuntimeException {

	public SocietyStatusConflictException(String message) {
		super(message);
	}
}
