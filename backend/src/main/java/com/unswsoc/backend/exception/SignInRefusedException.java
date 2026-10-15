package com.unswsoc.backend.exception;

public class SignInRefusedException extends RuntimeException {

	private final RefusalReason reason;

	public SignInRefusedException(RefusalReason reason) {
		super(reason.code());
		this.reason = reason;
	}

	public RefusalReason reason() {
		return reason;
	}
}
