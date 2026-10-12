package com.unswsoc.backend.security;

import com.unswsoc.backend.common.ApiError;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.access.AccessDeniedHandler;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

/** Global JSON handler for 401 and 403. Also covers CSRF failures (403). */
@Component
public class JsonAuthHandlers implements AuthenticationEntryPoint, AccessDeniedHandler {

	private final ObjectMapper mapper;

	public JsonAuthHandlers(ObjectMapper mapper) {
		this.mapper = mapper;
	}

	@Override
	public void commence(HttpServletRequest req, HttpServletResponse res, AuthenticationException e)
			throws IOException {
		write(res, ApiError.of(401, "UNAUTHENTICATED", "Sign in required"));
	}

	@Override
	public void handle(HttpServletRequest req, HttpServletResponse res, AccessDeniedException e)
			throws IOException {
		write(res, ApiError.of(403, "FORBIDDEN", "You don't have access to this"));
	}

	private void write(HttpServletResponse res, ApiError body) throws IOException {
		res.setStatus(body.status());
		res.setContentType(MediaType.APPLICATION_JSON_VALUE);
		mapper.writeValue(res.getOutputStream(), body);
	}
}
