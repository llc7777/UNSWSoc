package com.unswsoc.backend.exception;

import org.springframework.http.HttpStatus;

/** Why a ballot was refused. The names are the codes CastBallot's messages are keyed on. */
public enum BallotRefusal {
	NOT_A_MEMBER(HttpStatus.FORBIDDEN, "You're not a member of this society"),
	SOCIETY_SUSPENDED(HttpStatus.CONFLICT, SocietySuspendedException.MESSAGE),
	MEMBERSHIP_EXPIRED(HttpStatus.FORBIDDEN, "Your membership has expired"),
	MEMBERSHIP_REVOKED(HttpStatus.FORBIDDEN, "Your membership has been revoked"),
	MEMBERSHIP_NOT_STARTED(HttpStatus.FORBIDDEN, "Your membership hasn't started yet"),
	JOINED_AFTER_CUTOFF(HttpStatus.FORBIDDEN, "You joined after this vote's eligibility cut-off"),
	VOTE_NOT_OPEN(HttpStatus.CONFLICT, "This vote isn't open for ballots"),
	ALREADY_VOTED(HttpStatus.CONFLICT, "You have already voted in this vote");

	private final HttpStatus status;
	private final String message;

	BallotRefusal(HttpStatus status, String message) {
		this.status = status;
		this.message = message;
	}

	public HttpStatus status() {
		return status;
	}

	public String code() {
		return name();
	}

	public String message() {
		return message;
	}
}
