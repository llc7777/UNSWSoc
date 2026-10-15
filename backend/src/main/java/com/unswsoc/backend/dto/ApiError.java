package com.unswsoc.backend.dto;

import com.unswsoc.backend.config.RequestIdFilter;

/** Single JSON error shape for 401, 403 and refusals. */
public record ApiError(int status, String code, String message, String requestId) {

	public static ApiError of(int status, String code, String message) {
		return new ApiError(status, code, message, RequestIdFilter.current());
	}
}
