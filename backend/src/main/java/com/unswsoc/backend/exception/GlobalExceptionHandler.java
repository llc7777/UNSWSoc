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

	// The frontend needs to tell this apart from the other 409s on an event edit (started or cancelled)
	@ExceptionHandler(EventHasNonMembersException.class)
	ResponseEntity<ApiError> eventHasNonMembers(EventHasNonMembersException e) {
		return ResponseEntity.status(HttpStatus.CONFLICT).body(ApiError.of(409, "EVENT_HAS_NON_MEMBERS",
				"Students who aren't active members are registered, so the event can't be made members only."));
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
}
