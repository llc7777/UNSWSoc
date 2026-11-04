package com.unswsoc.backend.exception;

/** Revoking this membership would end the society's only president, so another must be assigned first. */
public class LastPresidentException extends ExecutiveRoleConflictException {

	public static final String CODE = "LAST_PRESIDENT";
	public static final String MESSAGE = "Assign another president before revoking the last one";

	public LastPresidentException() {
		super(MESSAGE);
	}
}
