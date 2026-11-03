package com.unswsoc.backend.exception;

import org.springframework.security.access.AccessDeniedException;

/** A current member who joined after the vote's eligibility cut-off. Answered with 403 like any denial. */
public class NotEligibleToVoteException extends AccessDeniedException {

	public NotEligibleToVoteException() {
		super("You joined after this vote's eligibility cut-off");
	}
}
