package com.unswsoc.backend.exception;

import com.unswsoc.backend.dto.ApiError;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * Do NOT add a catch-all @ExceptionHandler(Exception.class) here. AccessDeniedException from
 * @PreAuthorize must propagate to ExceptionTranslationFilter, which hands it to JsonAuthHandlers.
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

	@ExceptionHandler(SignInUnavailableException.class)
	ResponseEntity<ApiError> unavailable(SignInUnavailableException e) {
		return ResponseEntity.status(e.status())
				.header("Retry-After", Long.toString(e.retryAfterSeconds()))
				.body(ApiError.of(e.status().value(), "SIGN_IN_UNAVAILABLE", e.getMessage()));
	}

	// Event refusals each get their own code, so the page can say exactly why
	@ExceptionHandler(EventFullException.class)
	ResponseEntity<ApiError> eventFull(EventFullException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, EventFullException.CODE, EventFullException.MESSAGE));
	}

	@ExceptionHandler(AlreadyRegisteredException.class)
	ResponseEntity<ApiError> alreadyRegistered(AlreadyRegisteredException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, AlreadyRegisteredException.CODE, AlreadyRegisteredException.MESSAGE));
	}

	@ExceptionHandler(EventLockedException.class)
	ResponseEntity<ApiError> eventClosed(EventLockedException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, EventLockedException.CODE, EventLockedException.MESSAGE));
	}

	@ExceptionHandler(EventCancelledException.class)
	ResponseEntity<ApiError> eventCancelled(EventCancelledException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, EventCancelledException.CODE, EventCancelledException.MESSAGE));
	}

	@ExceptionHandler(EventNotEndedException.class)
	ResponseEntity<ApiError> eventNotEnded(EventNotEndedException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, EventNotEndedException.CODE, EventNotEndedException.MESSAGE));
	}

	@ExceptionHandler(NotRegisteredException.class)
	ResponseEntity<ApiError> notRegistered(NotRegisteredException e) {
		return ResponseEntity.status(HttpStatus.NOT_FOUND)
				.body(ApiError.of(404, NotRegisteredException.CODE, NotRegisteredException.MESSAGE));
	}

	@ExceptionHandler(NotActiveMemberException.class)
	ResponseEntity<ApiError> notActiveMember(NotActiveMemberException e) {
		return ResponseEntity.status(HttpStatus.FORBIDDEN)
				.body(ApiError.of(403, NotActiveMemberException.CODE, NotActiveMemberException.MESSAGE));
	}

	// The frontend needs to tell this apart from the other 409s on an event edit (started or cancelled)
	@ExceptionHandler(EventHasNonMembersException.class)
	ResponseEntity<ApiError> eventHasNonMembers(EventHasNonMembersException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(409, "EVENT_HAS_NON_MEMBERS",
				"Students who aren't active members are registered, so the event can't be made members only."));
	}

	// A 409 the revoke dialog can tell apart from "already revoked": ApiErrorController returns only the status
	@ExceptionHandler(LastPresidentException.class)
	ResponseEntity<ApiError> lastPresident(LastPresidentException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, LastPresidentException.CODE, LastPresidentException.MESSAGE));
	}

	@ExceptionHandler(SignInRefusedException.class)
	ResponseEntity<ApiError> refused(SignInRefusedException e) {
		var reason = e.reason();
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(ApiError.of(401, reason.code(), reason.message()));
	}

	@ExceptionHandler(BallotRefusedException.class)
	ResponseEntity<ApiError> ballotRefused(BallotRefusedException e) {
		var reason = e.reason();
		return ResponseEntity.status(reason.status())
				.body(ApiError.of(reason.status().value(), reason.code(), reason.message()));
	}

	// Coded, so the vote form can tell it apart from the 409 for a vote that already has ballots
	@ExceptionHandler(SocietySuspendedException.class)
	ResponseEntity<ApiError> societySuspended(SocietySuspendedException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT)
				.body(ApiError.of(409, SocietySuspendedException.CODE, SocietySuspendedException.MESSAGE));
	}
}
