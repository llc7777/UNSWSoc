package com.unswsoc.backend.exception;

import java.util.UUID;

/** Every place is taken. Answered as 409 EVENT_FULL by GlobalExceptionHandler. */
public class EventFullException extends RuntimeException {

	public static final String CODE = "EVENT_FULL";
	public static final String MESSAGE = "This event is full, so registration is closed";

	public EventFullException(UUID eventId) {
		super("Event " + eventId + " has no places left");
	}
}
