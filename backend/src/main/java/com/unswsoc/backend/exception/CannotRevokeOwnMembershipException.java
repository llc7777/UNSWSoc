package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** An executive asked to revoke their own membership, which would also end their own executive role. */
@ResponseStatus(HttpStatus.UNPROCESSABLE_ENTITY)
public class CannotRevokeOwnMembershipException extends RuntimeException {

	public CannotRevokeOwnMembershipException() {
		super("You cannot revoke your own membership");
	}
}
