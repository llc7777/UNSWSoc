package com.unswsoc.backend.controller;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.dto.ApiError;
import io.swagger.v3.oas.annotations.Hidden;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Renders every error that reaches Spring's /error dispatch (validation failures, ResponseStatusException,
 * exceptions annotated with @ResponseStatus, 404s and so on) as the same ApiError the rest of the API uses,
 * instead of Spring Boot's default body. Doing it here means no catch-all @ExceptionHandler is needed, so
 * AccessDeniedException still reaches the security handlers.
 *
 * <p>Only the status is used: exception messages can carry ids or request details, so none are returned.
 */
@RestController
@Hidden
public class ApiErrorController implements ErrorController {

	@RequestMapping("${server.error.path:/error}")
	public ResponseEntity<ApiError> error(HttpServletRequest request, HttpServletResponse response) {
		HttpStatus status = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE) instanceof Integer code
				&& HttpStatus.resolve(code) != null ? HttpStatus.resolve(code) : HttpStatus.INTERNAL_SERVER_ERROR;
		return ResponseEntity.status(status)
				.contentType(MediaType.APPLICATION_JSON)
				// The logging context is cleared once the original request ends, but RequestIdFilter
				// also put the ID in the response header, which survives into the error dispatch.
				.body(new ApiError(status.value(), status.name(), status.getReasonPhrase(),
						response.getHeader(RequestIdFilter.HEADER)));
	}
}
