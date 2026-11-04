package com.unswsoc.backend.exception;

import java.util.UUID;

/**
 * The event has started or was cancelled, so it can no longer be edited, cancelled or registered for. Answered as
 * 409 EVENT_CLOSED by GlobalExceptionHandler.
 */
public class EventLockedException extends RuntimeException {

	public static final String CODE = "EVENT_CLOSED";
	public static final String MESSAGE = "This event has started or was cancelled";

	public EventLockedException(UUID eventId) {
		super("Event " + eventId + " has started or was cancelled, so it can't be changed");
	}
}
