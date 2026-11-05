package com.unswsoc.backend.exception;

/** A cancelled event never ran, so it has no attendance to export. Answered as 409 EVENT_CANCELLED. */
public class EventCancelledException extends RuntimeException {

	public static final String CODE = "EVENT_CANCELLED";
	public static final String MESSAGE = "This event was cancelled, so it has no attendance to export";

	public EventCancelledException() {
		super(MESSAGE);
	}
}
