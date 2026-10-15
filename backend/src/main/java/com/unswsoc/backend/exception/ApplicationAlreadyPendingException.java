package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class ApplicationAlreadyPendingException extends RuntimeException {

	public ApplicationAlreadyPendingException(UUID societyId) {
		super("You already have a pending application to society " + societyId);
	}
}