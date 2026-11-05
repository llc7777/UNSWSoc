package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

/** The event has started or was cancelled, so it can no longer be edited or cancelled. */
@ResponseStatus(HttpStatus.CONFLICT)
public class EventLockedException extends RuntimeException {

	public EventLockedException(UUID eventId) {
		super("Event " + eventId + " has started or was cancelled, so it can't be changed");
	}
}
