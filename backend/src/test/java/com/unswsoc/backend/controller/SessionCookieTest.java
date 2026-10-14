package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.web.server.servlet.context.ServletWebServerApplicationContext;

/**
 * Talks to the embedded Tomcat over real HTTP, because MockMvc does not apply the container's
 * session cookie settings or timeout. Cookies are handled by hand since Java's cookie manager
 * would (correctly) refuse to send a Secure cookie over plain http.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
class SessionCookieTest {

	@LocalServerPort int port;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired ServletWebServerApplicationContext server;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final Map<String, String> cookies = new LinkedHashMap<>();
	private String lastSetCookie;

	@Test
	void sessionCookieIsHttpOnlySecureAndSameSite() throws Exception {
		send("GET", "/auth/csrf", null);
		send("POST", "/auth/signin/start", null);

		assertThat(lastSetCookie).startsWith("JSESSIONID=")
				.containsIgnoringCase("HttpOnly")
				.containsIgnoringCase("Secure")
				.containsIgnoringCase("SameSite=Lax");
	}

	@Test
	void idleSessionsExpireAfterThirtyMinutes() {
		assertThat(server.getServletContext().getSessionTimeout()).isEqualTo(30);
	}

	@Test
	void signingOutInvalidatesTheSessionOnTheServer() throws Exception {
		send("GET", "/auth/csrf", null);
		HttpResponse<String> start = send("POST", "/auth/signin/start", null);
		String requestId = JsonPath.read(start.body(), "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999));
		send("POST", "/auth/signin/result", "{\"requestId\":\"" + requestId + "\"}");
		HttpResponse<String> me = send("GET", "/auth/me", null);
		assertThat(me.statusCode()).isEqualTo(200);
		// What the profile menu shows (Storyboard 6): who, which roles, and how long an idle session lasts
		assertThat((String) JsonPath.read(me.body(), "$.displayName")).isNotBlank();
		assertThat((List<String>) JsonPath.read(me.body(), "$.roles")).containsExactly("STUDENT");
		assertThat((Integer) JsonPath.read(me.body(), "$.sessionTimeoutSeconds")).isEqualTo(30 * 60);
		String signedInSession = cookies.get("JSESSIONID");

		assertThat(send("POST", "/auth/logout", null).statusCode()).isEqualTo(204);

		// Replaying the old cookie, as someone who copied it would, gets nothing.
		cookies.put("JSESSIONID", signedInSession);
		HttpResponse<String> replay = send("GET", "/auth/me", null);
		assertThat(replay.statusCode()).isEqualTo(401);
		// The server no longer knows that session: the same signal as an idle timeout
		assertThat((String) JsonPath.read(replay.body(), "$.code")).isEqualTo("SESSION_EXPIRED");
	}

	@Test
	void callerWhoNeverSignedInIsNotToldTheirSessionExpired() throws Exception {
		HttpResponse<String> response = send("GET", "/auth/me", null);

		assertThat(response.statusCode()).isEqualTo(401);
		assertThat((String) JsonPath.read(response.body(), "$.code")).isEqualTo("UNAUTHENTICATED");
	}

	private HttpResponse<String> send(String method, String path, String json) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.method(method, json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
		if (json != null) {
			request.header("Content-Type", "application/json");
		}
		if (!cookies.isEmpty()) {
			request.header("Cookie", cookies.entrySet().stream().map(e -> e.getKey() + "=" + e.getValue())
					.reduce((a, b) -> a + "; " + b).orElse(""));
		}
		if (cookies.containsKey("XSRF-TOKEN")) {
			request.header("X-XSRF-TOKEN", cookies.get("XSRF-TOKEN"));
		}
		HttpResponse<String> response = http.send(request.build(), HttpResponse.BodyHandlers.ofString());
		for (String setCookie : response.headers().allValues("Set-Cookie")) {
			String pair = setCookie.substring(0, setCookie.indexOf(';') < 0 ? setCookie.length() : setCookie.indexOf(';'));
			cookies.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
			if (setCookie.startsWith("JSESSIONID=")) {
				lastSetCookie = setCookie;
			}
		}
		return response;
	}
}
