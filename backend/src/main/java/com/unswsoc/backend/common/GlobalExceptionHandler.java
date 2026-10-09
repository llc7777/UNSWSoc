package com.unswsoc.backend.common;

import com.unswsoc.backend.auth.SignInRefusedException;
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

	@ExceptionHandler(SignInRefusedException.class)
	ResponseEntity<ApiError> refused(SignInRefusedException e) {
		var reason = e.reason();
		return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
				.body(ApiError.of(401, reason.code(), reason.message()));
	}
}
