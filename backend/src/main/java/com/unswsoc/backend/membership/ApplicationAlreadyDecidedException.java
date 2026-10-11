package com.unswsoc.backend.membership;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class ApplicationAlreadyDecidedException extends RuntimeException {

	public ApplicationAlreadyDecidedException(Long applicationId, ApplicationStatus status) {
		super("Membership application " + applicationId + " is already " + status);
	}
}
