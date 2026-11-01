package com.unswsoc.backend.controller;

import jakarta.servlet.http.Cookie;
import java.net.HttpCookie;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

/** MockMvc browser using real Redis sessions, including rotation and invalidation. */
final class RedisTestBrowser {

	private final MockMvc mvc;
	private final SessionRepository<?> sessions;
	private volatile Cookie sessionCookie;
	private volatile String trackedSessionId;

	RedisTestBrowser(MockMvc mvc, SessionRepository<?> sessions) {
		this.mvc = mvc;
		this.sessions = sessions;
	}

	ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
		Cookie current = sessionCookie;
		if (current != null) {
			request.cookie(current);
		}
		return mvc.perform(request).andDo(result -> {
			for (String header : result.getResponse().getHeaders("Set-Cookie")) {
				for (HttpCookie cookie : HttpCookie.parse(header)) {
					if ("JSESSIONID".equals(cookie.getName()) && !cookie.getValue().isEmpty()) {
						sessionCookie = new Cookie(cookie.getName(), cookie.getValue());
						String id = decodedId(cookie.getValue());
						var stored = sessions.findById(id);
						if (trackedSessionId == null
								|| (stored != null && stored.getAttribute("SPRING_SECURITY_CONTEXT") != null)) {
							trackedSessionId = id;
						}
					}
				}
			}
		});
	}

	boolean isInvalid() {
		// A saved GET request can create a new anonymous session after invalidation.
		// Check the original authenticated (or pending) session, as MockHttpSession did.
		return trackedSessionId == null || sessions.findById(trackedSessionId) == null;
	}

	private static String decodedId(String cookieValue) {
		return new String(Base64.getDecoder().decode(cookieValue), StandardCharsets.UTF_8);
	}
}
