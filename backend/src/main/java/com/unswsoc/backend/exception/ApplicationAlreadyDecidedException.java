package com.unswsoc.backend.exception;

import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class ApplicationAlreadyDecidedException extends RuntimeException {

	public ApplicationAlreadyDecidedException(UUID applicationId, ApplicationStatus status) {
		super("Membership application " + applicationId + " is already " + status);
	}
}
