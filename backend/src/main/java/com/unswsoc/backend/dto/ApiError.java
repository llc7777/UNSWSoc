package com.unswsoc.backend.dto;

import com.unswsoc.backend.config.RequestIdFilter;
import io.swagger.v3.oas.annotations.media.Schema;

/** Shared JSON error contract; rejected inputs and provider details are never included. */
@Schema(description = "HTTP error with a safe message and server-generated correlation ID.")
public record ApiError(
		@Schema(description = "HTTP response status", example = "400") int status,
		@Schema(description = "Stable error code; callers should use this instead of parsing the message",
				example = "BAD_REQUEST") String code,
		@Schema(description = "Safe, user-facing explanation", example = "Bad Request") String message,
		@Schema(description = "Matches the X-Request-Id response header", format = "uuid") String requestId) {

	public static ApiError of(int status, String code, String message) {
		return new ApiError(status, code, message, RequestIdFilter.current());
	}
}
