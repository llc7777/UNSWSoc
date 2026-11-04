package com.unswsoc.backend.exception;

public class BallotRefusedException extends RuntimeException {

	private final BallotRefusal reason;

	public BallotRefusedException(BallotRefusal reason) {
		super(reason.message());
		this.reason = reason;
	}

	public BallotRefusal reason() {
		return reason;
	}
}
