package com.unswsoc.backend.exception;

/** Answered as 409 ALREADY_REGISTERED by GlobalExceptionHandler. */
public class AlreadyRegisteredException extends RuntimeException {

	public static final String CODE = "ALREADY_REGISTERED";
	public static final String MESSAGE = "You are already registered for this event";

	public AlreadyRegisteredException() {
		super(MESSAGE);
	}
}
