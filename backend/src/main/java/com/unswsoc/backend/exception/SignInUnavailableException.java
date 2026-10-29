package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;

/** Admission and runtime availability failures are retryable, not credential refusals. */
public class SignInUnavailableException extends RuntimeException {

	private final HttpStatus status;
	private final long retryAfterSeconds;

	public SignInUnavailableException(HttpStatus status, long retryAfterSeconds) {
		super("Sign-in is temporarily unavailable. Please try again shortly.");
		this.status = status;
		this.retryAfterSeconds = Math.max(1, retryAfterSeconds);
	}

	public HttpStatus status() {
		return status;
	}

	public long retryAfterSeconds() {
		return retryAfterSeconds;
	}
}
