package com.unswsoc.backend.exception;

/**
 * An edit would make an event members only while students who aren't active members are registered for it.
 * They would keep a place the new rule doesn't allow, so the edit is refused. Answered as 409
 * EVENT_HAS_NON_MEMBERS by GlobalExceptionHandler.
 */
public class EventHasNonMembersException extends RuntimeException {

	public EventHasNonMembersException(long nonMembers) {
		super(nonMembers + " registered students aren't active members");
	}
}
