package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.http.HttpMethod;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.client.ClientHttpRequest;
import org.springframework.mock.http.client.MockClientHttpRequest;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.client.ResponseCreator;
import org.springframework.web.client.RestClient;

/** Responses follow the CredWorks runtime OpenAPI (Session, Result, Error schemas). */
class CredWorksVcPlatformClientTest {

	static final String BASE = "http://credworks.test";
	static final String SESSION_ID = "s".repeat(43);
	static final String CAPABILITY = "c".repeat(43);
	static final String RESULT_URL = BASE + "/management/sessions/" + SESSION_ID + "/result";

	MockRestServiceServer server;
	CredWorksVcPlatformClient client;
	TestVcRequestStore requests;
	RestClient http;

	@BeforeEach
	void setUp() {
		RestClient.Builder builder = RestClient.builder().baseUrl(BASE);
		server = MockRestServiceServer.bindTo(builder).build();
		http = builder.build();
		requests = new TestVcRequestStore();
		client = new CredWorksVcPlatformClient(http,
				Clock.fixed(Instant.parse("2026-10-10T00:00:00Z"), ZoneOffset.UTC), requests);
	}

	@Test
	void startCreatesACredWorksSessionAndReturnsTheWalletHandoff() {
		server.expect(requestTo(BASE + "/management/sessions"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(jsonPath("$.profile").value("education_sign_in"))
				.andExpect(jsonPath("$.purpose").value("Student sign-in"))
				.andRespond(sessionCreated());

		PresentationRequest request = client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Student sign-in");

		server.verify();
		assertThat(request.walletUri()).isEqualTo(URI.create("openid4vp://authorize?request_uri=x"));
		assertThat(request.expiresAt()).isEqualTo(Instant.ofEpochSecond(1_791_600_120L));
		assertThat(request.simulated()).isFalse();
	}

	@Test
	void verifiedResultReturnsTheDisclosedClaims() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL))
				.andExpect(method(HttpMethod.POST))
				.andExpect(header("X-Session-Capability", CAPABILITY))
				.andRespond(withSuccess("""
						{"status":"verified","interaction_id":"%s",
						 "claims":{"enrolled":true,"institution_id":"unsw","student_id":"z1234567"},
						 "evidence":{"profile":"education_sign_in"}}
						""".formatted(requestId), MediaType.APPLICATION_JSON));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.isValid()).isTrue();
		assertThat(result.simulated()).isFalse();
		assertThat(result.claims()).isEqualTo(new VerifiedClaims("unsw", "z1234567"));
	}

	@Test
	void resultIsPendingWhileTheWalletHasNotAnswered() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL))
				.andRespond(error(HttpStatus.CONFLICT, "RESULT_PENDING"));

		assertThat(client.fetchResult(requestId).status()).isEqualTo(PresentationStatus.PENDING);
	}

	@Test
	void errorBodyWithExtraFieldsIsStillRead() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withStatus(HttpStatus.CONFLICT)
				.contentType(MediaType.APPLICATION_JSON)
				.body("{\"error\":{\"code\":\"RESULT_PENDING\",\"message\":\"Waiting for the wallet\"},\"request_id\":\"r1\"}"));

		assertThat(client.fetchResult(requestId).status()).isEqualTo(PresentationStatus.PENDING);
	}

	@ParameterizedTest
	@CsvSource({
		"FRESHNESS_CHECK_FAILED, EXPIRED",
		"STATUS_CHECK_FAILED, REVOKED",
		"ISSUER_NOT_AUTHORIZED, UNTRUSTED_ISSUER",
		"INVALID_SIGNATURE, INVALID",
		"BINDING_CHECK_FAILED, INVALID",
		"SOME_FUTURE_CODE, INVALID"
	})
	void refusedResultMapsTheRefusalCode(String code, PresentationStatus expected) {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"refused","interaction_id":"%s","error":{"code":"%s"}}
				""".formatted(requestId, code), MediaType.APPLICATION_JSON));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.status()).isEqualTo(expected);
		assertThat(result.reasonCode()).isEqualTo(RefusalCodes.safeCode(code));
		assertThat(result.claims()).isNull();
	}

	@Test
	void expiredSessionTimesOut() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(error(HttpStatus.GONE, "SESSION_EXPIRED"));

		assertThat(client.fetchResult(requestId).status()).isEqualTo(PresentationStatus.TIMED_OUT);
	}

	@Test
	void serviceErrorWithoutABodyIsAFailure() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.status()).isEqualTo(PresentationStatus.FAILED);
		assertThat(result.reasonCode()).isEqualTo("RUNTIME_UNAVAILABLE");
	}

	@Test
	void unreachableServiceIsAFailure() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(request -> {
			throw new IOException("connection refused");
		});

		assertThat(client.fetchResult(requestId).status()).isEqualTo(PresentationStatus.FAILED);
	}

	@Test
	void ambiguousFailureIsNeverRetriedAgainstTheNonIdempotentProvider() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(request -> {
			throw new IOException("connection lost after provider consumed the result");
		});

		assertThat(client.fetchResult(requestId).status()).isEqualTo(PresentationStatus.FAILED);
		assertThat(client.fetchResult(requestId).reasonCode()).isEqualTo("RESULT_UNCERTAIN");
		server.verify();
	}

	@Test
	void aNewClientCanFinishARequestCreatedByAnotherClient() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"verified","interaction_id":"%s",
				 "claims":{"enrolled":true,"institution_id":"unsw","student_id":"z1234567"}}
				""".formatted(requestId), MediaType.APPLICATION_JSON));
		var afterRestart = new CredWorksVcPlatformClient(http,
				Clock.fixed(Instant.parse("2026-10-10T00:00:01Z"), ZoneOffset.UTC), requests);

		assertThat(afterRestart.fetchResult(requestId).isValid()).isTrue();
		assertThat(client.fetchResult(requestId).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
		server.verify();
	}

	@Test
	void anExpiredOrAbandonedClaimCannotConsumeTheProviderAgain() {
		String requestId = startSignIn();
		requests.claim(requestId, Instant.parse("2026-10-10T00:00:00Z"), java.time.Duration.ofSeconds(30));
		var afterCrash = new CredWorksVcPlatformClient(http,
				Clock.fixed(Instant.parse("2026-10-10T00:00:31Z"), ZoneOffset.UTC), requests);

		assertThat(afterCrash.fetchResult(requestId).reasonCode()).isEqualTo("RESULT_UNCERTAIN");
		var expired = new CredWorksVcPlatformClient(http,
				Clock.fixed(Instant.ofEpochSecond(1_791_600_120L), ZoneOffset.UTC), requests);
		assertThat(expired.fetchResult(requestId).status()).isEqualTo(PresentationStatus.TIMED_OUT);
		server.verify();
	}

	@Test
	@ExtendWith(OutputCaptureExtension.class)
	void remoteErrorStringsCannotLeakSecretsIntoLogsOrResults(CapturedOutput output) {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(error(HttpStatus.BAD_REQUEST, CAPABILITY));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.reasonCode()).isEqualTo("UNEXPECTED_RESPONSE");
		assertThat(result.toString()).doesNotContain(CAPABILITY, SESSION_ID);
		assertThat(output.getAll()).doesNotContain(CAPABILITY, SESSION_ID);
	}

	@Test
	void verifiedResultForAnotherRequestIsNeverAccepted() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"verified","interaction_id":"someone-else",
				 "claims":{"enrolled":true,"institution_id":"unsw","student_id":"z1234567"}}
				""", MediaType.APPLICATION_JSON));

		assertThat(client.fetchResult(requestId).isValid()).isFalse();
	}

	@Test
	void signInWithoutADisclosedStudentIdIsInvalid() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"verified","interaction_id":"%s","claims":{"enrolled":true,"institution_id":"unsw"}}
				""".formatted(requestId), MediaType.APPLICATION_JSON));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.status()).isEqualTo(PresentationStatus.INVALID);
		assertThat(result.reasonCode()).isEqualTo("MISSING_DISCLOSURE");
	}

	@Test
	void awkwardStudentIdsAreHandedOnUntouchedForAuthServiceToJudge() {
		// The client does not standardise or judge the value. StudentId does that once, in AuthService.
		for (String disclosed : new String[] {"\"  Z1234567 \"", "\"\"", "\"   \"", "\"z1234567890\"", "1234567"}) {
			String requestId = startSignIn();
			server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
					{"status":"verified","interaction_id":"%s",
					 "claims":{"enrolled":true,"institution_id":"unsw","student_id":%s}}
					""".formatted(requestId, disclosed), MediaType.APPLICATION_JSON));

			PresentationResult result = client.fetchResult(requestId);

			assertThat(result.isValid()).as(disclosed).isTrue();
			assertThat(result.claims().studentId()).isEqualTo(disclosed.replace("\"", ""));
			server.reset();
		}
	}

	@Test
	void studentIdOfTheWrongJsonTypeIsAFailureNotAnAccount() {
		for (String disclosed : new String[] {"{\"zid\":\"z1234567\"}", "[\"z1234567\"]"}) {
			String requestId = startSignIn();
			server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
					{"status":"verified","interaction_id":"%s",
					 "claims":{"enrolled":true,"institution_id":"unsw","student_id":%s}}
					""".formatted(requestId, disclosed), MediaType.APPLICATION_JSON));

			PresentationResult result = client.fetchResult(requestId);

			assertThat(result.isValid()).as(disclosed).isFalse();
			server.reset();
		}
	}

	@Test
	void unenrolledStudentIsRefused() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"verified","interaction_id":"%s",
				 "claims":{"enrolled":false,"institution_id":"unsw","student_id":"z1234567"}}
				""".formatted(requestId), MediaType.APPLICATION_JSON));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.status()).isEqualTo(PresentationStatus.INVALID);
		assertThat(result.reasonCode()).isEqualTo("ENROLMENT_REQUIRED");
	}

	@Test
	void unexpectedResultShapeIsAFailure() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"something-new","interaction_id":"%s"}
				""".formatted(requestId), MediaType.APPLICATION_JSON));

		assertThat(client.fetchResult(requestId).status()).isEqualTo(PresentationStatus.FAILED);
	}

	@Test
	void finalResultCannotBeReplayed() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(withSuccess("""
				{"status":"refused","interaction_id":"%s","error":{"code":"STATUS_CHECK_FAILED"}}
				""".formatted(requestId), MediaType.APPLICATION_JSON));
		client.fetchResult(requestId);

		PresentationResult replay = client.fetchResult(requestId);

		server.verify(); // the replay never reached CredWorks
		assertThat(replay.status()).isEqualTo(PresentationStatus.INVALID);
		assertThat(replay.reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
	}

	@Test
	void startFailsLoudlyWhenCredWorksIsDown() {
		server.expect(requestTo(BASE + "/management/sessions")).andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

		assertThatThrownBy(() -> client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Student sign-in"))
				.isInstanceOf(VcPlatformException.class);
	}

	@Test
	void startRejectsASessionForAnotherRequest() {
		server.expect(requestTo(BASE + "/management/sessions")).andRespond(withSuccess("""
				{"session_id":"%s","interaction_id":"someone-else","correlation_capability":"%s",
				 "request_uri":"https://partner.test/r","activation_uri":"openid4vp://x","expires_at":1}
				""".formatted(SESSION_ID, CAPABILITY), MediaType.APPLICATION_JSON));

		assertThatThrownBy(() -> client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Student sign-in"))
				.isInstanceOf(VcPlatformException.class);
	}

	@Test
	void startRejectsAnIncompleteSession() {
		server.expect(requestTo(BASE + "/management/sessions")).andRespond(request -> withSuccess(
				"{\"interaction_id\":\"%s\"}".formatted(interactionId(request)), MediaType.APPLICATION_JSON)
				.createResponse(request));

		assertThatThrownBy(() -> client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Student sign-in"))
				.isInstanceOf(VcPlatformException.class);
	}

	static ResponseCreator error(HttpStatus status, String code) {
		return withStatus(status).contentType(MediaType.APPLICATION_JSON).body("{\"error\":{\"code\":\"" + code + "\"}}");
	}

	String startSignIn() {
		server.expect(requestTo(BASE + "/management/sessions")).andRespond(sessionCreated());
		String requestId = client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Student sign-in").requestId();
		server.verify();
		server.reset(); // allows the test's own expectations after this request
		return requestId;
	}

	/** Echoes the interaction_id our client generated, as CredWorks does. */
	static ResponseCreator sessionCreated() {
		return request -> withSuccess("""
				{"session_id":"%s","interaction_id":"%s","correlation_capability":"%s",
				 "request_uri":"https://partner.test/oid4vp/request/r",
				 "activation_uri":"openid4vp://authorize?request_uri=x","expires_at":1791600120}
				""".formatted(SESSION_ID, interactionId(request), CAPABILITY), MediaType.APPLICATION_JSON)
				.createResponse(request);
	}

	/** The interaction_id our client generated and sent in the create-session body. */
	static String interactionId(ClientHttpRequest request) throws IOException {
		String body = ((MockClientHttpRequest) request).getBodyAsString();
		Matcher id = Pattern.compile("\"interaction_id\":\"([^\"]+)\"").matcher(body);
		if (!id.find()) {
			throw new IOException("create-session body had no interaction_id");
		}
		return id.group(1);
	}
}
