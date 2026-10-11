package com.unswsoc.backend.membership;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.NOT_FOUND)
public class ApplicationNotFoundException extends RuntimeException {

	public ApplicationNotFoundException(Long applicationId) {
		super("No membership application " + applicationId + " in this society");
	}
}
