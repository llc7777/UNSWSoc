package com.unswsoc.backend.exception;

/**
 * A members only event, and the student isn't an active member of the society. An ordinary refusal, not a security
 * denial, so it is answered as 403 NOT_ACTIVE_MEMBER by GlobalExceptionHandler instead of being logged as one.
 */
public class NotActiveMemberException extends RuntimeException {

	public static final String CODE = "NOT_ACTIVE_MEMBER";
	public static final String MESSAGE = "Only active members of this society can register for this event";

	public NotActiveMemberException() {
		super(MESSAGE);
	}
}
