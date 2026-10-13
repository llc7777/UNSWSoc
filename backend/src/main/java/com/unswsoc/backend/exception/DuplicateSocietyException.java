package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class DuplicateSocietyException extends RuntimeException {

	public DuplicateSocietyException(String name) {
		super("A society called '" + name + "' already exists or is pending");
	}
}
