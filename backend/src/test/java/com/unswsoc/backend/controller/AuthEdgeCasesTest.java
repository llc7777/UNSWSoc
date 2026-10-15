package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.UserService;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

/**
 * Edge cases that need the real servlet container (MockMvc never performs the /error dispatch
 * and does not share sessions across requests the way a browser does) or real concurrency.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(AuthEdgeCasesTest.AnyEndpoint.class)
class AuthEdgeCasesTest {

	@LocalServerPort int port;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired UserRepository users;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired RoleRepository roles;
	@Autowired UserService userService;
	@Autowired CredentialVerificationResultRepository verifications;

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
	private final Map<String, String> cookies = new LinkedHashMap<>();

	@Test
	void badRequestFromASignedOutCallerIs400NotUnauthorised() throws Exception {
		send("GET", "/auth/csrf", null);

		HttpResponse<String> blank = send("POST", "/auth/signin/result", "{\"requestId\":\"\"}");
		HttpResponse<String> malformed = send("POST", "/auth/signin/result", "{not json");

		assertThat(blank.statusCode()).isEqualTo(400);
		assertThat(malformed.statusCode()).isEqualTo(400);
		assertThat((String) JsonPath.read(blank.body(), "$.code")).isEqualTo("BAD_REQUEST");
		assertThat((Integer) JsonPath.read(blank.body(), "$.status")).isEqualTo(400);
	}

	@Test
	void roleChangesApplyToTheAlreadySignedInSession() throws Exception {
		String zid = randomZid();
		signIn(zid);
		assertThat(send("GET", "/auth/me", null).body()).contains("STUDENT").doesNotContain("ADMIN");
		User user = users.findByStudentId(zid).orElseThrow();
		Role admin = roles.findById(RoleName.ADMIN).orElseGet(() -> roles.save(new Role(RoleName.ADMIN)));

		RoleAssignment promotion = assignments.save(new RoleAssignment(user, admin, null));
		assertThat(send("GET", "/auth/me", null).body()).contains("ADMIN");

		assignments.delete(promotion);
		assertThat(send("GET", "/auth/me", null).body()).doesNotContain("ADMIN");
	}

	@Test
	void csrfTokenIsRefreshedWhenSigningIn() throws Exception {
		send("GET", "/auth/csrf", null);
		String before = cookies.get("XSRF-TOKEN");
		assertThat(before).isNotBlank();

		signIn(randomZid());

		assertThat(cookies.get("XSRF-TOKEN")).isNotBlank().isNotEqualTo(before);
		// The new token works with the new session.
		assertThat(send("POST", "/auth/logout", null).statusCode()).isEqualTo(204);
	}

	@Test
	void everyKindOfErrorIsAnApiErrorAndLeaksNothing() throws Exception {
		signIn(randomZid());

		HttpResponse<String> annotated = send("GET", "/probe/annotated-exception", null);
		HttpResponse<String> statusException = send("GET", "/probe/status-exception", null);
		HttpResponse<String> unknown = send("GET", "/probe/no-such-route", null);

		assertApiError(annotated, 404, "NOT_FOUND");
		assertApiError(statusException, 409, "CONFLICT");
		assertApiError(unknown, 404, "NOT_FOUND");
		// Exception messages and ids stay on the server.
		assertThat(annotated.body()).doesNotContain("No society");
		assertThat(statusException.body()).doesNotContain("secret detail");
	}

	@Test
	void sessionIsEndedWhenItsAccountNoLongerExists() throws Exception {
		String zid = randomZid();
		signIn(zid);
		assertThat(send("GET", "/probe/any-signed-in-user", null).statusCode()).isEqualTo(200);

		User user = users.findByStudentId(zid).orElseThrow();
		assignments.deleteAll(assignments.findAllByUserId(user.getId()));
		// Sign-in saves a verification row (H18CBANANA-4) that also references the user
		verifications.deleteAll(verifications.findAllByUserId(user.getId()));
		users.delete(user);

		assertThat(send("GET", "/auth/me", null).statusCode()).isEqualTo(401);
		// The session must be gone, not just refused once: other endpoints stop accepting it too.
		assertThat(send("GET", "/probe/any-signed-in-user", null).statusCode()).isEqualTo(401);
	}

	@Test
	void simultaneousFirstSignInsForTheSameStudentCreateOneAccount() throws Exception {
		String zid = randomZid();
		int callers = 8;
		CountDownLatch go = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(callers);
		try {
			List<Future<Object>> results = new ArrayList<>();
			for (int i = 0; i < callers; i++) {
				results.add(pool.submit(() -> {
					go.await();
					return userService.findOrCreate(zid);
				}));
			}
			go.countDown();
			for (Future<Object> result : results) {
				assertThat(result.get()).isNotNull();
			}
		} finally {
			pool.shutdownNow();
		}

		assertThat(users.findAll().stream().filter(u -> zid.equals(u.getStudentId()))).hasSize(1);
	}

	private static void assertApiError(HttpResponse<String> response, int status, String code) {
		assertThat(response.statusCode()).isEqualTo(status);
		assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/json");
		assertThat((Integer) JsonPath.read(response.body(), "$.status")).isEqualTo(status);
		assertThat((String) JsonPath.read(response.body(), "$.code")).isEqualTo(code);
		assertThat((String) JsonPath.read(response.body(), "$.message")).isNotBlank();
		assertThat((String) JsonPath.read(response.body(), "$.requestId")).isNotBlank();
	}

	private void signIn(String zid) throws Exception {
		send("GET", "/auth/csrf", null);
		String requestId = JsonPath.read(send("POST", "/auth/signin/start", null).body(), "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		assertThat(send("POST", "/auth/signin/result", "{\"requestId\":\"" + requestId + "\"}").statusCode())
				.isEqualTo(200);
	}

	private static String randomZid() {
		return "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
	}

	private HttpResponse<String> send(String method, String path, String json) throws Exception {
		HttpRequest.Builder request = HttpRequest.newBuilder(URI.create("http://localhost:" + port + path))
				.method(method, json == null ? HttpRequest.BodyPublishers.noBody()
						: HttpRequest.BodyPublishers.ofString(json));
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
			int end = setCookie.indexOf(';') < 0 ? setCookie.length() : setCookie.indexOf(';');
			String pair = setCookie.substring(0, end);
			cookies.put(pair.substring(0, pair.indexOf('=')), pair.substring(pair.indexOf('=') + 1));
		}
		return response;
	}

	@TestComponent
	@RestController
	static class AnyEndpoint {

		/** Stands in for every endpoint that only needs a signed-in user. */
		@GetMapping("/probe/any-signed-in-user")
		String anySignedInUser() {
			return "ok";
		}

		/** An exception annotated with @ResponseStatus, as the society services throw. */
		@GetMapping("/probe/annotated-exception")
		String annotatedException() {
			throw new SocietyNotFoundException(UUID.randomUUID());
		}

		@GetMapping("/probe/status-exception")
		String statusException() {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "secret detail");
		}
	}
}
