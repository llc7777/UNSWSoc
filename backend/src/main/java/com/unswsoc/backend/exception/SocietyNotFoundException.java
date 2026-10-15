package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class SocietyNotFoundException extends RuntimeException {

	public SocietyNotFoundException(UUID societyId) {
		super("No society " + societyId);
	}
}
