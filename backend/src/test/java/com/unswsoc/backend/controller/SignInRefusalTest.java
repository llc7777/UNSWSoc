package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** End to end through HTTP, with EDU_VC in test mode playing the wallet. */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SignInRefusalTest {

	// Distinctive value so a leak into the logs is unmistakable.
	private static final String SENTINEL_ZID = "z9999123";

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired UserRepository users;
	@Autowired CredentialVerificationResultRepository verifications;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired org.springframework.jdbc.core.JdbcTemplate jdbc;

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource({
		"EXPIRED,          CREDENTIAL_EXPIRED,      FRESHNESS_CHECK_FAILED",
		"REVOKED,          CREDENTIAL_REVOKED,      STATUS_CHECK_FAILED",
		"TAMPERED,         CREDENTIAL_INVALID,      INVALID_SIGNATURE",
		"NOT_ENROLLED,     CREDENTIAL_INVALID,      ENROLMENT_REQUIRED",
		"UNTRUSTED_ISSUER, ISSUER_UNTRUSTED,        ISSUER_NOT_AUTHORIZED",
		"TIMED_OUT,        REQUEST_TIMED_OUT,       SESSION_EXPIRED",
		"SERVICE_OUTAGE,   CREDENTIAL_UNVERIFIABLE, RUNTIME_UNAVAILABLE",
	})
	void refusalCreatesNoSessionOrAccount(SimulatedOutcome outcome, String code, String vcCode, CapturedOutput output)
			throws Exception {
		long usersBefore = users.count();
		var session = new RedisTestBrowser(mvc, sessions);
		String requestId = start(session);
		wallet.present(requestId, outcome, SENTINEL_ZID);

		var result = result(session, requestId)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.message").isNotEmpty())
				.andExpect(header().exists(RequestIdFilter.HEADER))
				.andReturn();

		// No session, no account, no verification saved
		assertThat(session.isInvalid()).isTrue();
		assertThat(users.count()).isEqualTo(usersBefore);
		assertThat(users.findByStudentId(SENTINEL_ZID)).isEmpty();

		// Logged with the reason and request ID, and no claim values
		assertThat(output.getOut())
				.contains("event=signin_refused reason=" + code + " vcCode=" + vcCode)
				.contains("requestId=" + result.getResponse().getHeader(RequestIdFilter.HEADER))
				.doesNotContain(SENTINEL_ZID);
	}

	@Test
	void validCredentialSignsInAndCannotBeReplayed() throws Exception {
		// Unique per run: the database outlives a single test run.
		String zid = randomZid();
		var session = new RedisTestBrowser(mvc, sessions);
		String requestId = start(session);

		result(session, requestId).andExpect(status().isAccepted()).andExpect(jsonPath("$.status").value("PENDING"));

		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		result(session, requestId).andExpect(status().isOk()).andExpect(jsonPath("$.roles[0]").value("STUDENT"));
		session.perform(get("/auth/me")).andExpect(status().isOk());
		var created = users.findByStudentId(zid).orElseThrow();
		// Names are shown to other users, so nothing about the account may be derived from the zID.
		assertThat(created.getDisplayName()).doesNotContainIgnoringCase(zid);
		assertThat(created.getEmail()).doesNotContainIgnoringCase(zid);

		// The same requestId again, even from the signed-in browser, is refused.
		result(session, requestId).andExpect(status().isUnauthorized());
	}

	@Test
	void onlyTheFirstSignInReportsANewAccount(CapturedOutput output) throws Exception {
		String zid = randomZid();
		long usersBefore = users.count();

		signIn(zid)
				.andExpect(jsonPath("$.firstSignIn").value(true))
				.andExpect(jsonPath("$.studentId").value(zid))
				.andExpect(jsonPath("$.verifiedAt").isNotEmpty());
		signIn(zid)
				.andExpect(jsonPath("$.firstSignIn").value(false));

		// One account for the student, holding only the disclosed zID
		assertThat(users.count()).isEqualTo(usersBefore + 1);
		var user = users.findByStudentId(zid).orElseThrow();

		// Each sign-in saved one VALID verification, with no application attached
		var saved = verifications.findAllByUserId(user.getId());
		assertThat(saved).hasSize(2).allSatisfy(v -> {
			assertThat(v.getVerificationPurpose()).isEqualTo(VerificationPurpose.STUDENT_ELIGIBILITY);
			assertThat(v.getVerificationStatus()).isEqualTo(VerificationStatus.VALID);
		});
		assertThat(output.getOut()).doesNotContain(zid);
	}

	@ParameterizedTest(name = "[{index}] {1}")
	@CsvSource(delimiter = '|', value = {
		"1234567|STUDENT_ID_INVALID",
		"z12345a|STUDENT_ID_INVALID",
		"z 234567|STUDENT_ID_INVALID",
		"z12345678|STUDENT_ID_TOO_LONG",
		"z1234567890123456789012345|STUDENT_ID_TOO_LONG",
	})
	void malformedOrOverlengthStudentIdIsRefusedWithItsOwnCodeAndNothingIsStored(
			String disclosed, String code, CapturedOutput output) throws Exception {
		long usersBefore = users.count();
		var session = new MockHttpSession();
		String requestId = start(session);
		wallet.present(requestId, SimulatedOutcome.VALID, disclosed);

		result(session, requestId)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.message").isNotEmpty());

		assertThat(session.isInvalid()).isTrue();
		assertThat(users.count()).isEqualTo(usersBefore);
		assertThat(output.getOut()).contains("event=signin_refused reason=" + code).doesNotContain(disclosed);
	}

	@Test
	void equivalentStudentIdVariantsSignInToTheSameSingleAccount() throws Exception {
		String zid = randomZid();
		long usersBefore = users.count();

		signIn(zid).andExpect(jsonPath("$.firstSignIn").value(true)).andExpect(jsonPath("$.studentId").value(zid));
		signIn(zid.toUpperCase()).andExpect(jsonPath("$.firstSignIn").value(false))
				.andExpect(jsonPath("$.studentId").value(zid));
		signIn("  " + zid + "\t").andExpect(jsonPath("$.firstSignIn").value(false))
				.andExpect(jsonPath("$.studentId").value(zid));

		assertThat(users.count()).isEqualTo(usersBefore + 1);
		assertThat(users.findByStudentId(zid)).isPresent();
	}

	@Test
	void simultaneousFirstSignInsWithDifferentSpellingsOfOneIdMakeOneAccount() throws Exception {
		String zid = randomZid();
		long usersBefore = users.count();
		String[] spellings = {zid, zid.toUpperCase(), " " + zid, zid + " ", "\t" + zid.toUpperCase()};
		var start = new java.util.concurrent.CountDownLatch(1);
		var pool = java.util.concurrent.Executors.newFixedThreadPool(spellings.length);
		try {
			var attempts = new java.util.ArrayList<java.util.concurrent.Future<Boolean>>();
			for (String spelling : spellings) {
				attempts.add(pool.submit(() -> {
					start.await();
					var result = signIn(spelling).andReturn().getResponse().getContentAsString();
					return (Boolean) JsonPath.read(result, "$.firstSignIn");
				}));
			}
			start.countDown();
			int created = 0;
			for (var attempt : attempts) {
				if (attempt.get(30, java.util.concurrent.TimeUnit.SECONDS)) {
					created++;
				}
			}

			assertThat(created).as("exactly one sign-in reports the new account").isEqualTo(1);
			assertThat(users.count()).isEqualTo(usersBefore + 1);
			assertThat(users.findByStudentId(zid)).isPresent();
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	void firstSignInWithAnUppercaseOrPaddedIdStoresTheCanonicalForm() throws Exception {
		String zid = randomZid();

		signIn(" " + zid.toUpperCase() + " ").andExpect(jsonPath("$.studentId").value(zid));

		assertThat(users.findByStudentId(zid).orElseThrow().getStudentId()).isEqualTo(zid);
	}

	@Test
	void databaseRejectsAStudentIdThatBypassesTheServiceLayer() {
		// ddl-auto=update does not add a check constraint to a users table that already exists, so a stale
		// local schema is skipped here until versioned migrations land.
		Integer present = jdbc.queryForObject(
				"select count(*) from pg_constraint where conname = 'ck_users_student_id_format'", Integer.class);
		org.junit.jupiter.api.Assumptions.assumeTrue(present != null && present == 1,
				"schema predates ck_users_student_id_format");

		for (String bad : new String[] {"Z1234567", "z123456", "z12345678", " z1234567"}) {
			org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
					"insert into users (id, display_name, email, student_id, status, created_at, updated_at) "
							+ "values (gen_random_uuid(), 'x', ?, ?, 'ACTIVE', now(), now())",
					UUID.randomUUID() + "@unsw.invalid", bad))
					.isInstanceOf(org.springframework.dao.DataAccessException.class);
		}
	}

	@Test
	void suspendedAccountIsRefusedAtSignInWithNoSession() throws Exception {
		String zid = randomZid();
		signIn(zid);
		var user = users.findByStudentId(zid).orElseThrow();
		setStatus(user, UserStatus.SUSPENDED);
		long verificationsBefore = verifications.findAllByUserId(user.getId()).size();

		var session = new RedisTestBrowser(mvc, sessions);
		String requestId = start(session);
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		result(session, requestId)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("ACCOUNT_SUSPENDED"));

		assertThat(session.isInvalid()).isTrue();
		assertThat(verifications.findAllByUserId(user.getId())).hasSize((int) verificationsBefore);

		// Reinstated: the same student can sign in again
		setStatus(user, UserStatus.ACTIVE);
		signIn(zid);
	}

	private void setStatus(com.unswsoc.backend.entity.User user, UserStatus status) {
		user.setStatus(status);
		users.save(user);
	}

	@Test
	void requestStartedInAnotherBrowserIsRefused(CapturedOutput output) throws Exception {
		var victim = new RedisTestBrowser(mvc, sessions);
		String requestId = start(victim);
		wallet.present(requestId, SimulatedOutcome.VALID, SENTINEL_ZID);

		result(new RedisTestBrowser(mvc, sessions), requestId)
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("CREDENTIAL_INVALID"));

		assertThat(users.findByStudentId(SENTINEL_ZID)).isEmpty();
		assertThat(output.getOut()).contains("vcCode=REQUEST_NOT_BOUND");
	}

	private static String randomZid() {
		return "z" + java.util.concurrent.ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
	}

	private ResultActions signIn(String zid) throws Exception {
		var session = new RedisTestBrowser(mvc, sessions);
		String requestId = start(session);
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		return result(session, requestId).andExpect(status().isOk());
	}

	private String start(RedisTestBrowser session) throws Exception {
		String body = session.perform(post("/auth/signin/start").with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.walletUri").isNotEmpty())
				.andExpect(jsonPath("$.requestedClaims").isArray())
				.andExpect(jsonPath("$.simulated").value(true))
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.requestId");
	}

	private ResultActions result(RedisTestBrowser session, String requestId) throws Exception {
		return session.perform(post("/auth/signin/result").with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + requestId + "\"}"));
	}
}
