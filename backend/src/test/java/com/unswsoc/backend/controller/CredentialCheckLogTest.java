package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;

/**
 * The credential check log through HTTP: sign-in writes entries without claim values, admins can filter all
 * of them, an executive sees only their own society's, and nothing can edit or delete an entry. Entries are
 * kept for good, so every test finds its own by a unique society or user instead of counting rows.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class CredentialCheckLogTest {

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired CredentialCheckLog checkLog;
	@Autowired JdbcTemplate jdbc;

	private RedisTestBrowser browser;
	private User user;
	private String zid;
	/** The log holds no user, so a test finds its own rows by when they were written. */
	private Instant since;

	@BeforeEach
	void signedInStudent() throws Exception {
		since = Instant.now();
		zid = randomZid();
		browser = new RedisTestBrowser(mvc, sessions);
		signIn(browser, zid, SimulatedOutcome.VALID);
		user = users.findByStudentId(zid).orElseThrow();
	}

	@Test
	void aPassedSignInIsLoggedWithTimeActionResultAndReason() throws Exception {
		assign(RoleName.ADMIN, null);

		browser.perform(get("/admin/credential-checks").param("from", since.toString()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].action").value("SIGN_IN"))
				.andExpect(jsonPath("$.content[0].result").value("PASSED"))
				.andExpect(jsonPath("$.content[0].reason").value("VERIFIED"))
				.andExpect(jsonPath("$.content[0].checkedAt").isNotEmpty());
	}

	@Test
	void aRefusedSignInIsLoggedWithItsReason() throws Exception {
		var refused = new RedisTestBrowser(mvc, sessions);
		long before = count("select count(*) from credential_check_log where action = 'SIGN_IN' and reason = 'FRESHNESS_CHECK_FAILED'");

		String requestId = start(refused);
		wallet.present(requestId, SimulatedOutcome.EXPIRED, randomZid());
		result(refused, requestId).andExpect(status().isUnauthorized());

		assertThat(count("select count(*) from credential_check_log where action = 'SIGN_IN' and result = 'REFUSED' "
				+ "and reason = 'FRESHNESS_CHECK_FAILED'")).isEqualTo(before + 1);
	}

	@Test
	void aSuspendedAccountsRefusedSignInIsLogged() throws Exception {
		user.setStatus(UserStatus.SUSPENDED);
		users.save(user);

		var again = new RedisTestBrowser(mvc, sessions);
		String requestId = start(again);
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		result(again, requestId).andExpect(status().isUnauthorized());

		assertThat(jdbc.queryForObject("select count(*) from credential_check_log where checked_at >= ? "
				+ "and result = 'REFUSED' and reason = 'ACCOUNT_SUSPENDED'", Long.class, Timestamp.from(since)))
				.isEqualTo(1);
	}

	@Test
	void noClaimValueEverReachesTheLog() {
		List<String> rows = jdbc.queryForList(
				"select concat_ws('|', id, checked_at, action, result, reason, society_id, event_id, request_id) "
						+ "from credential_check_log where checked_at >= ?", String.class, Timestamp.from(since));

		assertThat(rows).isNotEmpty().allSatisfy(row -> assertThat(row.toLowerCase()).doesNotContain(zid));
		assertThat(jdbc.queryForList("select column_name from information_schema.columns "
				+ "where table_name = 'credential_check_log' and table_schema = current_schema()", String.class))
				.noneMatch(column -> column.contains("claim") || column.contains("student") || column.contains("token")
						|| column.contains("user"));
	}

	@Test
	void anAdminCanFilterByActionResultSocietyEventAndTime() throws Exception {
		assign(RoleName.ADMIN, null);
		UUID society = society().getId();
		UUID event = UUID.randomUUID();
		checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.PASSED, "VERIFIED", society, event);
		checkLog.record(CredentialCheckAction.VOTING_ELIGIBILITY, CredentialCheckResult.REFUSED, "CREDENTIAL_REVOKED", society, null);

		String forSociety = "?societyId=" + society;
		search("/admin/credential-checks" + forSociety).andExpect(jsonPath("$.totalElements").value(2));
		search("/admin/credential-checks" + forSociety + "&action=EVENT_CHECK_IN")
				.andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].eventId").value(event.toString()));
		search("/admin/credential-checks" + forSociety + "&result=REFUSED")
				.andExpect(jsonPath("$.totalElements").value(1)).andExpect(jsonPath("$.content[0].reason").value("CREDENTIAL_REVOKED"));
		search("/admin/credential-checks?eventId=" + event).andExpect(jsonPath("$.totalElements").value(1));
		search("/admin/credential-checks" + forSociety + "&from=2999-01-01T00:00:00Z").andExpect(jsonPath("$.totalElements").value(0));
		search("/admin/credential-checks" + forSociety + "&to=2000-01-01T00:00:00Z").andExpect(jsonPath("$.totalElements").value(0));
	}

	@Test
	void newestEntriesComeFirstAndOversizedPagesAreRejected() throws Exception {
		assign(RoleName.ADMIN, null);
		UUID society = society().getId();
		for (String reason : new String[] {"FIRST", "SECOND", "THIRD"}) {
			checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED, reason, society, null);
		}

		search("/admin/credential-checks?societyId=" + society + "&size=2")
				.andExpect(jsonPath("$.content.length()").value(2))
				.andExpect(jsonPath("$.content[0].reason").value("THIRD"))
				.andExpect(jsonPath("$.totalPages").value(2));
		search("/admin/credential-checks?societyId=" + society + "&size=200")
				.andExpect(jsonPath("$.size").value(200))
				.andExpect(jsonPath("$.content.length()").value(3));
		browser.perform(get("/admin/credential-checks?societyId=" + society + "&size=100000"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
				.andExpect(jsonPath("$.requestId").isNotEmpty());
	}

	@Test
	void anExecutiveSeesOnlyTheirOwnSocietysEntries() throws Exception {
		Society mine = society();
		Society other = society();
		assign(RoleName.EXECUTIVE, mine);
		checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.PASSED, "VERIFIED", mine.getId(), null);
		checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED, "OTHER_SOCIETY_ONLY", other.getId(), null);

		search("/executive/societies/" + mine.getId() + "/credential-checks")
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].societyId").value(mine.getId().toString()));
		// Asking for another society through the filter cannot widen the scope
		search("/executive/societies/" + mine.getId() + "/credential-checks?societyId=" + other.getId())
				.andExpect(jsonPath("$.totalElements").value(1))
				.andExpect(jsonPath("$.content[0].reason").value("VERIFIED"));
		browser.perform(get("/executive/societies/" + other.getId() + "/credential-checks"))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"));
		// The all-societies log is for admins only
		browser.perform(get("/admin/credential-checks")).andExpect(status().isForbidden());
	}

	@Test
	void studentsAndSignedOutVisitorsCannotReadTheLog() throws Exception {
		UUID society = society().getId();

		browser.perform(get("/admin/credential-checks")).andExpect(status().isForbidden());
		browser.perform(get("/executive/societies/" + society + "/credential-checks")).andExpect(status().isForbidden());
		mvc.perform(get("/admin/credential-checks")).andExpect(status().isUnauthorized());
		mvc.perform(get("/executive/societies/" + society + "/credential-checks")).andExpect(status().isUnauthorized());
	}

	@Test
	void thePortalOffersNoWayToEditOrDeleteAnEntry() throws Exception {
		assign(RoleName.ADMIN, null);
		String id = JsonPath.read(browser.perform(get("/admin/credential-checks").param("from", since.toString()))
				.andReturn().getResponse().getContentAsString(), "$.content[0].id");

		for (String url : new String[] {"/admin/credential-checks", "/admin/credential-checks/" + id}) {
			browser.perform(delete(url).with(csrf())).andExpect(status().is4xxClientError());
			browser.perform(put(url).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().is4xxClientError());
			browser.perform(patch(url).with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().is4xxClientError());
		}
		browser.perform(post("/admin/credential-checks").with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{}"))
				.andExpect(status().is4xxClientError());
		assertThat(count("select count(*) from credential_check_log where id = '" + id + "'")).isEqualTo(1);
	}

	@Test
	void theDatabaseRefusesToChangeOrRemoveAnEntryEvenFromOutsideThePortal() {
		assertThatThrownBy(() -> jdbc.update("update credential_check_log set reason = 'EDITED' where checked_at >= ?", Timestamp.from(since)))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.update("delete from credential_check_log where checked_at >= ?", Timestamp.from(since)))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThatThrownBy(() -> jdbc.execute("truncate credential_check_log"))
				.isInstanceOf(DataAccessException.class).hasMessageContaining("append-only");
		assertThat(jdbc.queryForObject("select count(*) from credential_check_log where checked_at >= ?", Long.class,
				Timestamp.from(since))).isPositive();
	}

	@Test
	void aReasonThatIsNotAPlainCodeIsStoredAsUnknownSoItCannotOverflowOrCarryAValue() throws Exception {
		assign(RoleName.ADMIN, null);
		UUID society = society().getId();
		for (String reason : new String[] {"X".repeat(500), null, "", "has spaces and z1234567", "lower_case"}) {
			checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED, reason, society, null);
		}
		checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED, "CREDENTIAL_REVOKED", society, null);

		search("/admin/credential-checks?societyId=" + society).andExpect(jsonPath("$.totalElements").value(6));
		search("/admin/credential-checks?societyId=" + society + "&size=1")
				.andExpect(jsonPath("$.content[0].reason").value("CREDENTIAL_REVOKED"));
		assertThat(count("select count(*) from credential_check_log where society_id = '" + society + "' and reason = 'UNKNOWN'"))
				.isEqualTo(5);
	}

	@Test
	void requestsThatNeverReachedACredentialCheckAreNotLogged() throws Exception {
		long before = count("select count(*) from credential_check_log");
		var stranger = new RedisTestBrowser(mvc, sessions);

		// Someone else's request ID, and one that does not exist: nothing was verified, so nothing is logged
		String someonesRequest = start(browser);
		result(stranger, someonesRequest).andExpect(status().isUnauthorized());
		result(stranger, UUID.randomUUID().toString()).andExpect(status().isUnauthorized());

		assertThat(count("select count(*) from credential_check_log")).isEqualTo(before);
	}

	@Test
	void entriesWithTheSameTimestampKeepOneOrderAcrossPages() throws Exception {
		assign(RoleName.ADMIN, null);
		UUID society = society().getId();
		java.time.Instant same = java.time.Instant.parse("2026-11-01T00:00:00Z");
		for (int i = 0; i < 6; i++) {
			jdbc.update("insert into credential_check_log (id, checked_at, action, result, reason, society_id) "
					+ "values (gen_random_uuid(), ?, 'EVENT_CHECK_IN', 'PASSED', 'VERIFIED', ?)",
					java.sql.Timestamp.from(same), society);
		}

		java.util.Set<String> seen = new java.util.HashSet<>();
		for (int page = 0; page < 3; page++) {
			String body = search("/admin/credential-checks?societyId=" + society + "&size=2&page=" + page)
					.andReturn().getResponse().getContentAsString();
			seen.addAll(JsonPath.<java.util.List<String>>read(body, "$.content[*].id"));
		}
		assertThat(seen).hasSize(6);
	}

	@Test
	void aFailureToWriteTheLogDoesNotBlockTheCheckAndNeverEchoesTheOriginalReason(CapturedOutput output) {
		String raw = "free text with " + zid;

		// A null action makes the write fail, as a database error would
		org.junit.jupiter.api.Assertions.assertDoesNotThrow(() ->
				checkLog.record(null, CredentialCheckResult.REFUSED, raw, null, null));

		assertThat(output.getOut()).contains("event=credential_check_log_failed").contains("reason=UNKNOWN")
				.doesNotContain(raw).doesNotContain(zid);
	}

	private org.springframework.test.web.servlet.ResultActions search(String url) throws Exception {
		return browser.perform(get(url)).andExpect(status().isOk());
	}

	private long count(String sql) {
		Long n = jdbc.queryForObject(sql, Long.class);
		return n == null ? 0 : n;
	}

	private void signIn(RedisTestBrowser who, String id, SimulatedOutcome outcome) throws Exception {
		String requestId = start(who);
		wallet.present(requestId, outcome, id);
		result(who, requestId).andExpect(status().isOk());
	}

	private String start(RedisTestBrowser who) throws Exception {
		String body = who.perform(post("/auth/signin/start").with(csrf())).andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.requestId");
	}

	private org.springframework.test.web.servlet.ResultActions result(RedisTestBrowser who, String requestId) throws Exception {
		return who.perform(post("/auth/signin/result").with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content("{\"requestId\":\"" + requestId + "\"}"));
	}

	private Society society() {
		return societies.save(new Society("s-" + UUID.randomUUID(), "Society", "Test society", SocietyStatus.APPROVED));
	}

	private RoleAssignment assign(RoleName name, Society society) {
		Role role = roles.findById(name).orElseGet(() -> roles.save(new Role(name)));
		return assignments.save(new RoleAssignment(user, role, society));
	}

	private static String randomZid() {
		return "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
	}
}
