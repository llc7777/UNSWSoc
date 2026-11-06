package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.annotation.Transactional;

/** Real MVC and security failures must keep one safe JSON contract, including HTTP negotiation errors. */
@SpringBootTest(properties = "app.seed.enabled=false")
@AutoConfigureMockMvc
@Transactional
class ApiRequestValidationTests {

	private static final String SECRET = "private-request-secret";

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;
	@Autowired EventRepository events;
	@Autowired VoteRepository votes;

	private RedisTestBrowser browser;
	private User user;
	private Society society;

	@BeforeEach
	void signInWithAnApprovedSociety() throws Exception {
		browser = new RedisTestBrowser(mvc, sessions);
		String zid;
		do {
			zid = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
		} while (users.findByStudentId(zid).isPresent());
		String start = browser.perform(post("/auth/signin/start").with(csrf()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(start, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		browser.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + requestId + "\"}")).andExpect(status().isOk());
		user = users.findByStudentId(zid).orElseThrow();
		society = societies.save(new Society("request-validation-" + UUID.randomUUID(), "Validation Society", "About",
				SocietyStatus.APPROVED));
	}

	@ParameterizedTest
	@MethodSource("invalidEventBodies")
	void rejectsInvalidJsonAndEventFieldsWithoutSavingOrEchoingTheRequest(String body) throws Exception {
		assign(RoleName.EXECUTIVE);
		expectError(browser.perform(post(eventPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body)), 400, "BAD_REQUEST");
		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	private static Stream<String> invalidEventBodies() {
		String valid = validEventBody();
		return Stream.of(
				"{\"title\":\"" + SECRET + "\",",
				"null",
				"{}",
				valid.replace("\"title\":\"" + SECRET + "\"", "\"title\":null"),
				valid.replace("\"capacity\":40", "\"capacity\":null"),
				valid.replace("\"capacity\":40", "\"capacity\":\"" + SECRET + "\""),
				valid.replace("\"capacity\":40", "\"capacity\":{}"),
				valid.replace("\"capacity\":40", "\"capacity\":2147483648"),
				valid.replace("\"capacity\":40", "\"capacity\":0"),
				valid.replace("\"capacity\":40", "\"capacity\":10001"),
				valid.replace("\"eligibility\":\"ALL_STUDENTS\"", "\"eligibility\":\"" + SECRET + "\""),
				valid.replace("\"eligibility\":\"ALL_STUDENTS\"", "\"eligibility\":null"),
				valid.replaceFirst("\"startsAt\":\"[^\"]+\"", "\"startsAt\":\"" + SECRET + "\""),
				valid.replaceFirst("\"endsAt\":\"[^\"]+\"", "\"endsAt\":null"),
				valid.replace("\"location\":\"J17\"", "\"location\":\" \""));
	}

	@Test
	void rejectsAMissingRequestBodyWithoutChangingTheDatabase() throws Exception {
		assign(RoleName.EXECUTIVE);
		expectError(browser.perform(post(eventPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON)),
				400, "BAD_REQUEST");
		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	@Test
	void rejectsAnEventWindowThatCollapsesAtDatabasePrecision() throws Exception {
		assign(RoleName.EXECUTIVE);
		Instant start = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		String body = validEventBody()
				.replaceFirst("\"startsAt\":\"[^\"]+\"", "\"startsAt\":\"" + start.plusNanos(1) + "\"")
				.replaceFirst("\"endsAt\":\"[^\"]+\"", "\"endsAt\":\"" + start.plusNanos(2) + "\"");
		expectError(browser.perform(post(eventPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(body)), 400, "BAD_REQUEST");
		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	@Test
	void rejectsAVoteWindowThatCollapsesAtDatabasePrecision() throws Exception {
		assign(RoleName.EXECUTIVE);
		Instant open = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		String body = """
				{"title":"%s","opensAt":"%s","closesAt":"%s","eligibilityCutoff":"%s",
				 "options":["Yes","No"]}
				""".formatted(SECRET, open.plusNanos(1), open.plusNanos(2), open.minusSeconds(1));
		expectError(browser.perform(post("/societies/" + society.getId() + "/votes").with(csrf())
				.contentType(MediaType.APPLICATION_JSON).content(body)), 400, "BAD_REQUEST");
		assertThat(votes.findAllBySocietyIdOrderByOpensAtDesc(society.getId())).isEmpty();
	}

	@Test
	void rejectsAVoteEditWindowThatCollapsesAtDatabasePrecisionWithoutChangingTheVote() throws Exception {
		assign(RoleName.EXECUTIVE);
		Instant open = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		String body = """
				{"title":"%s","opensAt":"%s","closesAt":"%s","eligibilityCutoff":"%s",
				 "options":["Yes","No"]}
				""".formatted(SECRET, open, open.plusSeconds(60), open.minusSeconds(1));
		String path = "/societies/" + society.getId() + "/votes";
		String created = browser.perform(post(path).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
		String id = JsonPath.read(created, "$.voteId");
		String invalid = body.replace("\"closesAt\":\"" + open.plusSeconds(60) + "\"",
				"\"closesAt\":\"" + open.plusNanos(1) + "\"");
		expectError(browser.perform(put(path + "/" + id).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(invalid)), 400, "BAD_REQUEST");
		assertThat(votes.findById(UUID.fromString(id)).orElseThrow().getClosesAt()).isEqualTo(open.plusSeconds(60));
	}

	@Test
	void rejectsInvalidUuidInAJsonBody() throws Exception {
		assign(RoleName.EXECUTIVE);
		expectError(browser.perform(post("/societies/" + society.getId() + "/executives").with(csrf())
				.contentType(MediaType.APPLICATION_JSON)
				.content("{\"membershipId\":\"" + SECRET + "!\",\"title\":\"Secretary\"}")),
				400, "BAD_REQUEST");
	}

	@ParameterizedTest
	@ValueSource(strings = {"/societies/private-request-secret", "/societies?category=private-request-secret",
			"/societies?page=private-request-secret", "/societies?size=2147483648"})
	void rejectsPathAndQueryTypeMismatches(String path) throws Exception {
		expectError(browser.perform(get(path)), 400, "BAD_REQUEST");
	}

	@ParameterizedTest
	@ValueSource(strings = {"page=-1", "size=0", "size=201", "page=private-request-secret",
			"action=private-request-secret", "result=private-request-secret", "societyId=private-request-secret",
			"eventId=private-request-secret", "userId=private-request-secret", "from=private-request-secret",
			"to=private-request-secret", "from=2035-01-02T00:00:00Z&to=2035-01-01T00:00:00Z",
			"from=2035-01-01T00:00:00Z&to=2035-01-01T00:00:00Z"})
	void rejectsInvalidCredentialLogFiltersAndPaging(String query) throws Exception {
		assign(RoleName.ADMIN);
		expectError(browser.perform(get("/admin/credential-checks?" + query)), 400, "BAD_REQUEST");
	}

	@Test
	void methodNotAllowedKeepsItsAllowHeader() throws Exception {
		expectError(browser.perform(delete("/societies/" + society.getId()).with(csrf())),
				405, "METHOD_NOT_ALLOWED").andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")));
	}

	@Test
	void unsupportedContentTypeKeepsItsAcceptHeader() throws Exception {
		assign(RoleName.EXECUTIVE);
		expectError(browser.perform(post(eventPath()).with(csrf()).contentType(MediaType.TEXT_PLAIN)
				.content(SECRET)), 415, "UNSUPPORTED_MEDIA_TYPE")
				.andExpect(header().string(HttpHeaders.ACCEPT, containsString(MediaType.APPLICATION_JSON_VALUE)));
		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	@Test
	void unacceptableResponseFormatStillReturnsASafeJsonError() throws Exception {
		expectError(browser.perform(get("/societies").accept(MediaType.APPLICATION_XML)), 406, "NOT_ACCEPTABLE");
	}

	@Test
	void authenticationRoleAndCsrfFailuresKeepTheirDistinctStatuses() throws Exception {
		expectError(mvc.perform(get(eventPath())), 401, "UNAUTHENTICATED");
		expectError(browser.perform(get("/admin/credential-checks")), 403, "FORBIDDEN");
		expectError(browser.perform(post(eventPath()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(validEventBody())), 403, "NOT_SOCIETY_EXECUTIVE");
		assign(RoleName.EXECUTIVE);
		expectError(browser.perform(post(eventPath()).contentType(MediaType.APPLICATION_JSON)
				.content(validEventBody())), 403, "CSRF_INVALID");
		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	@Test
	void aSignedOutMalformedSignInRequestIsBadRequestRatherThanUnauthenticated() throws Exception {
		expectError(mvc.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + SECRET + "\",")), 400, "BAD_REQUEST");
	}

	private static ResultActions expectError(ResultActions response, int statusCode, String code) throws Exception {
		return response.andExpect(status().is(statusCode))
				.andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
				.andExpect(jsonPath("$.status").value(statusCode))
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.message").isNotEmpty())
				.andExpect(header().exists(RequestIdFilter.HEADER))
				.andExpect(result -> {
					String body = result.getResponse().getContentAsString();
					String id = JsonPath.read(body, "$.requestId");
					assertThat(id).isEqualTo(result.getResponse().getHeader(RequestIdFilter.HEADER));
					assertThat(UUID.fromString(id)).isNotNull();
					assertThat(body).doesNotContain(SECRET, "java.lang", "tools.jackson", "org.springframework");
				});
	}

	private void assign(RoleName name) {
		Role role = roles.findById(name).orElseGet(() -> roles.save(new Role(name)));
		assignments.saveAndFlush(new RoleAssignment(user, role, name == RoleName.EXECUTIVE ? society : null));
	}

	private String eventPath() {
		return "/societies/" + society.getId() + "/events";
	}

	private static String validEventBody() {
		Instant start = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		return """
				{"title":"%s","location":"J17","startsAt":"%s","endsAt":"%s",
				 "capacity":40,"eligibility":"ALL_STUDENTS"}
				""".formatted(SECRET, start, start.plus(1, ChronoUnit.HOURS));
	}
}
