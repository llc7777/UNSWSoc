package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class MembershipAlreadyRevokedException extends RuntimeException {

	public MembershipAlreadyRevokedException(UUID membershipId) {
		super("Membership " + membershipId + " is already revoked");
	}
}
