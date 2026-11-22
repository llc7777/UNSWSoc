package com.unswsoc.backend.exception;

/** Attendance is exported once the event is over, so the list is final. Answered as 409 EVENT_NOT_ENDED. */
public class EventNotEndedException extends RuntimeException {

	public static final String CODE = "EVENT_NOT_ENDED";
	public static final String MESSAGE = "Attendance can be exported once the event has ended";

	public EventNotEndedException() {
		super(MESSAGE);
	}
}
