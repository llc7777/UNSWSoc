package com.unswsoc.backend.exception;

import java.util.UUID;

import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.ResponseStatus;

@ResponseStatus(HttpStatus.CONFLICT)
public class EventFullException extends RuntimeException {

	public EventFullException(UUID eventId) {
		super("Event " + eventId + " has no places left");
	}
}
