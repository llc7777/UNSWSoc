package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.BAD_REQUEST)
public class InvalidDisplayNameException extends RuntimeException {

	public InvalidDisplayNameException(String message) {
		super(message);
	}
}
