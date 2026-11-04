package com.unswsoc.backend.exception;

import org.springframework.security.access.AccessDeniedException;

/** Only the society's active members and executives can see its votes. Answered with 403 like any denial. */
public class NotSocietyMemberException extends AccessDeniedException {

	public NotSocietyMemberException() {
		super("Not a member of this society");
	}
}
