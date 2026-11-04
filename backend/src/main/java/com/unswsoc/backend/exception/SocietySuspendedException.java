package com.unswsoc.backend.exception;

/** The society is suspended, so its votes are paused until an admin reactivates it. */
public class SocietySuspendedException extends RuntimeException {

	public static final String CODE = "SOCIETY_SUSPENDED";
	public static final String MESSAGE = "This society is suspended, so its votes are paused";

	public SocietySuspendedException() {
		super(MESSAGE);
	}
}
