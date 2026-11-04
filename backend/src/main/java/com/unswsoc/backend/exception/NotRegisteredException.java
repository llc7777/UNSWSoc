package com.unswsoc.backend.exception;

/** The student has no registration for this event to cancel. Answered as 404 NOT_REGISTERED by GlobalExceptionHandler. */
public class NotRegisteredException extends RuntimeException {

	public static final String CODE = "NOT_REGISTERED";
	public static final String MESSAGE = "You are not registered for this event";

	public NotRegisteredException() {
		super(MESSAGE);
	}
}
