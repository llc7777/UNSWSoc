package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.io.IOException;
import java.net.URI;
import java.time.Clock;
import com.unswsoc.backend.exception.RefusalReason;
import com.unswsoc.backend.exception.SignInRefusedException;
import com.unswsoc.backend.service.AuthService;
import com.unswsoc.backend.service.RedisSignInCoordinator;
import com.unswsoc.backend.service.SignInAdmission;
import com.unswsoc.backend.service.SignInAdmissionProperties;
import com.unswsoc.backend.service.UserService;
import java.time.Duration;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.web.authentication.session.SessionAuthenticationStrategy;
import org.springframework.security.web.context.SecurityContextRepository;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.Map;
import java.util.LinkedHashMap;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.Arguments;
import java.util.stream.Stream;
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
import tools.jackson.databind.ObjectMapper;

/** Responses follow the CredWorks runtime OpenAPI (Session, Result, Error schemas). */
class CredWorksVcPlatformClientTest {

	static final String BASE = "http://credworks.test";
	static final String SESSION_ID = "s".repeat(43);
	static final String CAPABILITY = "c".repeat(43);
	static final String RESULT_URL = BASE + "/management/sessions/" + SESSION_ID + "/result";
	static final Instant NOW = Instant.parse("2026-10-10T00:00:00Z");
	static final CredWorksTrust TRUST = new CredWorksTrust("unsw", "did:web:issuer.test", "did:web:verifier.test",
			"i".repeat(43), "v".repeat(43));
	static final ObjectMapper JSON = new ObjectMapper();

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
				Clock.fixed(NOW, ZoneOffset.UTC), requests, TRUST);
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
				.andRespond(verified(requestId, evidence(), Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.isValid()).isTrue();
		assertThat(result.simulated()).isFalse();
		assertThat(result.claims()).isEqualTo(new VerifiedClaims("unsw", "z1234567"));
	}

	@ParameterizedTest
	@MethodSource("evidenceMismatches")
	void refusesUntrustedOrIncompleteEvidence(String field, Object value) {
		String requestId = startSignIn();
		Map<String, Object> proof = evidence();
		proof.put(field, value);
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, proof,
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.isValid()).isFalse();
		assertThat(result.claims()).isNull();
		assertThat(client.fetchResult(requestId).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
	}

	static Stream<Arguments> evidenceMismatches() {
		Stream<Arguments> missing = evidence().keySet().stream().map(field -> Arguments.of(field, null));
		Stream<Arguments> wrong = Stream.of(
				Arguments.of("issuer_did", "did:web:other.test"),
				Arguments.of("verifier_did", "did:web:other.test"),
				Arguments.of("issuer_public_jwk_sha256_thumbprint", "x".repeat(43)),
				Arguments.of("verifier_public_jwk_sha256_thumbprint", "x".repeat(43)),
				Arguments.of("holder_public_jwk_sha256_thumbprint", "bad"),
				Arguments.of("credential_type", "OtherCredential"),
				Arguments.of("definition_id", "urn:other:education"),
				Arguments.of("definition_version", "2"),
				Arguments.of("profile", "education_eligibility"),
				Arguments.of("claim_paths", List.of(List.of("credentialSubject", "enrolled"))),
				Arguments.of("claim_paths", List.of(List.of("otherSubject", "enrolled"),
						List.of("credentialSubject", "institution_id"), List.of("credentialSubject", "student_id"))),
				Arguments.of("claim_paths", List.of(List.of("credentialSubject", "enrolled"),
						List.of("credentialSubject", "enrolled"), List.of("credentialSubject", "student_id"))),
				Arguments.of("verified_at", NOW.getEpochSecond() - 1),
				Arguments.of("verified_at", NOW.getEpochSecond() + 1),
				Arguments.of("expires_at", NOW.getEpochSecond()),
				Arguments.of("expires_at", NOW.getEpochSecond() - 1));
		return Stream.concat(missing, wrong);
	}

	@Test
	void missingEvidenceCannotAuthenticate() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, null,
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));
		assertThat(client.fetchResult(requestId).isValid()).isFalse();
	}

	@Test
	void fractionalEvidenceDeadlineIsPreserved() {
		String requestId = startSignIn();
		Map<String, Object> proof = evidence();
		proof.put("expires_at", new java.math.BigDecimal(NOW.getEpochSecond() + ".5"));
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, proof,
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));
		assertThat(client.fetchResult(requestId).isValid()).isTrue();
	}

	@ParameterizedTest
	@CsvSource({"institution_id,other", "enrolled,true", "extra_claim,unexpected"})
	void wrongInstitutionTypesAndExtraDisclosuresAreRefused(String field, String value) {
		String requestId = startSignIn();
		Map<String, Object> claims = new LinkedHashMap<>(Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567"));
		claims.put(field, value);
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidence(), claims));
		assertThat(client.fetchResult(requestId).isValid()).isFalse();
	}

	@Test
	void eligibilityAcceptsOnlyItsOwnDisclosureSet() {
		server.expect(requestTo(BASE + "/management/sessions")).andRespond(sessionCreated());
		String requestId = client.startPresentation(PresentationProfile.STUDENT_ELIGIBILITY, "Eligibility").requestId();
		server.reset();
		Map<String, Object> proof = evidence();
		proof.put("profile", "education_eligibility");
		proof.put("claim_paths", List.of(List.of("credentialSubject", "enrolled"), List.of("credentialSubject", "institution_id")));
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, proof, Map.of("enrolled", true, "institution_id", "unsw")));
		assertThat(client.fetchResult(requestId).claims()).isEqualTo(new VerifiedClaims("unsw", null));
	}

	static Map<String, Object> evidence() {
		Map<String, Object> proof = new LinkedHashMap<>();
		proof.put("issuer_did", TRUST.issuerDid());
		proof.put("verifier_did", TRUST.verifierDid());
		proof.put("issuer_public_jwk_sha256_thumbprint", TRUST.issuerKeyThumbprint());
		proof.put("verifier_public_jwk_sha256_thumbprint", TRUST.verifierKeyThumbprint());
		proof.put("holder_public_jwk_sha256_thumbprint", "h".repeat(43));
		proof.put("credential_type", "UniversityEducationCredential");
		proof.put("definition_id", "urn:credworks:education");
		proof.put("definition_version", "1");
		proof.put("profile", "education_sign_in");
		proof.put("claim_paths", PresentationProfile.STUDENT_SIGN_IN.requestedClaims().stream()
				.map(claim -> List.of("credentialSubject", claim)).toList());
		proof.put("verified_at", NOW.getEpochSecond());
		proof.put("expires_at", NOW.getEpochSecond() + 120);
		return proof;
	}

	static ResponseCreator verified(String requestId, Map<String, Object> proof, Map<String, Object> claims) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("status", "verified");
		body.put("interaction_id", requestId);
		body.put("claims", claims);
		body.put("evidence", proof);
		return withSuccess(JSON.writeValueAsString(body), MediaType.APPLICATION_JSON);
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
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidence(),
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));
		var afterRestart = new CredWorksVcPlatformClient(http,
				Clock.fixed(NOW.plusSeconds(1), ZoneOffset.UTC), requests, TRUST);

		assertThat(afterRestart.fetchResult(requestId).isValid()).isTrue();
		assertThat(client.fetchResult(requestId).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
		server.verify();
	}

	@Test
	void verificationAfterRequestCreationRemainsValidAfterRestart() {
		String requestId = startSignIn();
		Map<String, Object> proof = evidence();
		proof.put("verified_at", NOW.plusSeconds(10).getEpochSecond());
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, proof,
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));
		var afterRestart = new CredWorksVcPlatformClient(http,
				Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC), requests, TRUST);

		assertThat(afterRestart.fetchResult(requestId).isValid()).isTrue();
		server.verify();
	}

	@Test
	void verificationBeforeOriginalRequestCreationIsRejectedAfterRestart() {
		String requestId = startSignIn();
		Map<String, Object> proof = evidence();
		proof.put("verified_at", NOW.minusSeconds(1).getEpochSecond());
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, proof,
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));
		var afterRestart = new CredWorksVcPlatformClient(http,
				Clock.fixed(NOW.plusSeconds(30), ZoneOffset.UTC), requests, TRUST);

		PresentationResult result = afterRestart.fetchResult(requestId);

		assertThat(result.reasonCode()).isEqualTo("RESULT_INVALID");
		assertThat(result.claims()).isNull();
		assertThat(afterRestart.fetchResult(requestId).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
		server.verify();
	}

	@Test
	void legacyRequestWithoutCreationTimeCannotAuthenticate() {
		String requestId = "legacy-request";
		requests.create(requestId, new VcRequestStore.Request(PresentationProfile.STUDENT_SIGN_IN,
				null, NOW.plusSeconds(120), false, SESSION_ID, CAPABILITY, null, null));
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidence(),
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", "z1234567")));

		PresentationResult result = client.fetchResult(requestId);

		assertThat(result.reasonCode()).isEqualTo("RESULT_INVALID");
		assertThat(result.claims()).isNull();
		server.verify();
	}

	@Test
	void anExpiredOrAbandonedClaimCannotConsumeTheProviderAgain() {
		String requestId = startSignIn();
		requests.claim(requestId, Instant.parse("2026-10-10T00:00:00Z"), java.time.Duration.ofSeconds(30));
		var afterCrash = new CredWorksVcPlatformClient(http,
				Clock.fixed(NOW.plusSeconds(31), ZoneOffset.UTC), requests, TRUST);

		assertThat(afterCrash.fetchResult(requestId).reasonCode()).isEqualTo("RESULT_UNCERTAIN");
		var expired = new CredWorksVcPlatformClient(http,
				Clock.fixed(Instant.ofEpochSecond(1_791_600_120L), ZoneOffset.UTC), requests, TRUST);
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
	void aTrustedResultWithoutAStudentIdIsReportedAsMissingNotGenerallyInvalid() {
		for (Map<String, Object> claims : List.of(
				Map.<String, Object>of("enrolled", true, "institution_id", "unsw"),
				nullStudentId())) {
			String requestId = startSignIn();
			server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidenceFor(false), claims));

			PresentationResult result = client.fetchResult(requestId);

			assertThat(result.status()).isEqualTo(PresentationStatus.INVALID);
			assertThat(result.reasonCode()).isEqualTo("STUDENT_ID_MISSING");
			assertThat(result.claims()).isNull();
			server.reset();
		}
	}

	@Test
	void aMissingStudentIdIsAlsoAcceptedWhenTheProofStillListsIt() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidenceFor(true),
				Map.of("enrolled", true, "institution_id", "unsw")));

		assertThat(client.fetchResult(requestId).reasonCode()).isEqualTo("STUDENT_ID_MISSING");
	}

	@Test
	void aMissingStudentIdNeverHidesAFailedTrustCheck() {
		// Each of these would be refused for its own reason if the student ID were present, and still is.
		Map<String, Object> omitted = Map.of("enrolled", true, "institution_id", "unsw");
		Map<String, Object> otherInstitution = Map.of("enrolled", true, "institution_id", "other");
		Map<String, Object> unenrolled = Map.of("enrolled", false, "institution_id", "unsw");
		Map<String, Object> extraClaim = Map.of("enrolled", true, "institution_id", "unsw", "email", "x@y.test");
		Map<String, Object> untrustedProof = evidenceFor(false);
		untrustedProof.put("issuer_did", "did:web:other.test");
		Map<String, Object> stale = evidenceFor(false);
		stale.put("expires_at", NOW.getEpochSecond() - 1);
		Map<String, Object> strayPath = evidenceFor(false);
		strayPath.put("claim_paths", List.of(List.of("credentialSubject", "enrolled"),
				List.of("credentialSubject", "institution_id"), List.of("credentialSubject", "email")));

		assertMissingIdRefusedAs(evidenceFor(false), otherInstitution, "INSTITUTION_NOT_ALLOWED");
		assertMissingIdRefusedAs(evidenceFor(false), unenrolled, "ENROLMENT_REQUIRED");
		assertMissingIdRefusedAs(evidenceFor(false), extraClaim, "RESULT_INVALID");
		assertMissingIdRefusedAs(untrustedProof, omitted, "RESULT_INVALID");
		assertMissingIdRefusedAs(strayPath, omitted, "RESULT_INVALID");
		assertMissingIdRefusedAs(stale, omitted, "EVIDENCE_STALE");
	}

	@Test
	void aStudentIdOfTheWrongTypeStaysAMalformedDisclosureNotAMissingOne() {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidence(),
				Map.of("enrolled", true, "institution_id", "unsw", "student_id", 1234567)));

		assertThat(client.fetchResult(requestId).reasonCode()).isEqualTo("MISSING_DISCLOSURE");
	}

	@Test
	void theRealAdaptersMissingStudentIdReachesTheStudentFacingRefusal() {
		// Real adapter into the real AuthService: no hand-built PresentationResult in between.
		var users = mock(UserService.class);
		var coordinator = mock(RedisSignInCoordinator.class);
		var clock = Clock.fixed(NOW, ZoneOffset.UTC);
		var admission = new SignInAdmission(clock,
				new SignInAdmissionProperties(32, 12, Duration.ofSeconds(5), Duration.ofMinutes(10)), true);
		var auth = new AuthService(client, users, mock(SecurityContextRepository.class),
				mock(SessionAuthenticationStrategy.class), admission, coordinator);
		String requestId = startSignIn();
		var session = new MockHttpSession();
		var req = new MockHttpServletRequest();
		req.setSession(session);
		when(coordinator.isBound(session.getId(), requestId)).thenReturn(true);
		when(coordinator.clear(anyString(), anyString())).thenReturn(true);
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidenceFor(false),
				Map.of("enrolled", true, "institution_id", "unsw")));

		assertThatThrownBy(() -> auth.completeSignIn(requestId, req, new MockHttpServletResponse()))
				.isInstanceOfSatisfying(SignInRefusedException.class,
						refused -> assertThat(refused.reason()).isEqualTo(RefusalReason.STUDENT_ID_MISSING));

		assertThat(session.isInvalid()).isTrue();
		verifyNoInteractions(users);
	}

	private void assertMissingIdRefusedAs(Map<String, Object> proof, Map<String, Object> claims, String code) {
		String requestId = startSignIn();
		server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, proof, claims));

		assertThat(client.fetchResult(requestId).reasonCode()).as(claims.toString()).isEqualTo(code);
		server.reset();
	}

	private static Map<String, Object> nullStudentId() {
		Map<String, Object> claims = new LinkedHashMap<>();
		claims.put("enrolled", true);
		claims.put("institution_id", "unsw");
		claims.put("student_id", null);
		return claims;
	}

	/** The proof for a result whose student ID was not shared; withStudentIdPath keeps the undisclosed path listed. */
	private static Map<String, Object> evidenceFor(boolean withStudentIdPath) {
		Map<String, Object> proof = evidence();
		List<List<String>> paths = new java.util.ArrayList<>(List.of(List.of("credentialSubject", "enrolled"),
				List.of("credentialSubject", "institution_id")));
		if (withStudentIdPath) {
			paths.add(List.of("credentialSubject", "student_id"));
		}
		proof.put("claim_paths", paths);
		return proof;
	}

	@Test
	void awkwardStudentIdsAreHandedOnUntouchedForAuthServiceToJudge() {
		// The client does not standardise or judge the value. StudentId does that once, in AuthService.
		for (String disclosed : new String[] {"  Z1234567 ", "", "   ", "z1234567890", "1234567"}) {
			String requestId = startSignIn();
			server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidence(),
					Map.of("enrolled", true, "institution_id", "unsw", "student_id", disclosed)));

			PresentationResult result = client.fetchResult(requestId);

			assertThat(result.isValid()).as(disclosed).isTrue();
			assertThat(result.claims().studentId()).isEqualTo(disclosed);
			server.reset();
		}
	}

	@Test
	void studentIdOfTheWrongJsonTypeIsAFailureNotAnAccount() {
		// Trusted evidence is present, so the refusal can only come from the student_id type.
		for (Object disclosed : new Object[] {Map.of("zid", "z1234567"), List.of("z1234567")}) {
			String requestId = startSignIn();
			server.expect(requestTo(RESULT_URL)).andRespond(verified(requestId, evidence(),
					Map.of("enrolled", true, "institution_id", "unsw", "student_id", disclosed)));

			PresentationResult result = client.fetchResult(requestId);

			assertThat(result.isValid()).as(disclosed.toString()).isFalse();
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
