package com.unswsoc.backend.config;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.UUID;
import org.slf4j.MDC;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/** Runs before Spring Security so every log line and error body can carry the request ID. */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE)
public class RequestIdFilter extends OncePerRequestFilter {

	public static final String HEADER = "X-Request-Id";
	public static final String MDC_KEY = "requestId";

	@Override
	protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
			throws ServletException, IOException {
		// Generated server-side; a client-supplied ID is not trusted.
		String id = UUID.randomUUID().toString();
		MDC.put(MDC_KEY, id);
		res.setHeader(HEADER, id);
		try {
			chain.doFilter(req, res);
		} finally {
			MDC.remove(MDC_KEY);
		}
	}

	public static String current() {
		return MDC.get(MDC_KEY);
	}
}
