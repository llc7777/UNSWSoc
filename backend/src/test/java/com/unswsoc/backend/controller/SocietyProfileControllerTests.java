package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.dto.SocietyLinkRequest;
import com.unswsoc.backend.dto.UpdateSocietyProfileRequest;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.SocietyProfileService;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.MethodSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.seed.enabled=false")
@AutoConfigureMockMvc
class SocietyProfileControllerTests {

	private static final String VALID = """
			{"description":"Updated society description","category":"CULTURAL", "links":[
			 {"label":"Website","url":"https://example.test/society"},
			 {"label":"Community","url":"http://community.example.test/join"}]}
			""";

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;
	@Autowired SocietyProfileService profiles;
	@Autowired JdbcTemplate jdbc;

	private RedisTestBrowser browser;
	private User user;
	private Society society;

	@BeforeEach
	void setUp() throws Exception {
		browser = new RedisTestBrowser(mvc, sessions);
		String zid = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
		String started = browser.perform(post("/auth/signin/start").with(csrf()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(started, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		browser.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + requestId + "\"}")).andExpect(status().isOk());
		user = users.findByStudentId(zid).orElseThrow();
		society = society(SocietyStatus.APPROVED);
	}

	@Test
	void savedProfileIsCommittedAndShownByAFreshPublicRequest() throws Exception {
		assign(RoleName.EXECUTIVE, society);
		browser.perform(get(url())).andExpect(status().isOk())
				.andExpect(jsonPath("$.description").value("Original description"))
				.andExpect(jsonPath("$.links").isEmpty());

		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.description").value("Updated society description"))
				.andExpect(jsonPath("$.category").value("CULTURAL"))
				.andExpect(jsonPath("$.links[0].label").value("Website"));

		// These reads use new persistence contexts after the update transaction has committed.
		assertThat(jdbc.queryForObject("SELECT description FROM societies WHERE id = ?", String.class, society.getId()))
				.isEqualTo("Updated society description");
		assertThat(jdbc.queryForList("SELECT url FROM society_links WHERE society_id = ? ORDER BY position",
				String.class, society.getId()))
				.containsExactly("https://example.test/society", "http://community.example.test/join");
		browser.perform(get("/societies/" + society.getId())).andExpect(status().isOk())
				.andExpect(jsonPath("$.description").value("Updated society description"))
				.andExpect(jsonPath("$.category").value("CULTURAL"))
				.andExpect(jsonPath("$.links[1].url").value("http://community.example.test/join"));
		browser.perform(get("/societies").param("search", society.getName()).param("category", "CULTURAL"))
				.andExpect(status().isOk()).andExpect(jsonPath("$.content[0].id").value(society.getId().toString()));
	}

	@Test
	void changingOnlyLinksAlsoUpdatesTheProfileTimestamp() throws Exception {
		assign(RoleName.EXECUTIVE, society);
		Instant previous = Instant.parse("2020-01-01T00:00:00Z");
		jdbc.update("UPDATE societies SET updated_at = ? WHERE id = ?", Timestamp.from(previous), society.getId());
		save("""
				{"description":"Original description","category":"SPECIAL_INTEREST","links":[
				 {"label":"Website","url":"https://example.test"}]}
				""");
		assertThat(jdbc.queryForObject("SELECT updated_at FROM societies WHERE id = ?",
				Timestamp.class, society.getId()).toInstant()).isAfter(previous);
		browser.perform(get("/societies/" + society.getId())).andExpect(status().isOk())
				.andExpect(jsonPath("$.description").value("Original description"))
				.andExpect(jsonPath("$.category").value("SPECIAL_INTEREST"))
				.andExpect(jsonPath("$.links[0].url").value("https://example.test"));
	}

	@Test
	void linksCanBeReorderedReplacedAndClearedAndCategoryCanBeUnset() throws Exception {
		assign(RoleName.EXECUTIVE, society);
		save(VALID);
		save("""
				{"description":" Replaced description ","category":null,"links":[
				 {"label":" Community ","url":"https://community.example.test/new"},
				 {"label":"Website","url":"https://example.test/new"}]}
				""");
		browser.perform(get("/societies/" + society.getId())).andExpect(status().isOk())
				.andExpect(jsonPath("$.description").value("Replaced description"))
				.andExpect(jsonPath("$.category").doesNotExist())
				.andExpect(jsonPath("$.links[0].label").value("Community"))
				.andExpect(jsonPath("$.links[1].url").value("https://example.test/new"));
		save("{\"description\":\"No links\",\"category\":null,\"links\":[]}");
		browser.perform(get("/societies/" + society.getId())).andExpect(jsonPath("$.links").isEmpty());
		assertThat(jdbc.queryForObject("SELECT count(*) FROM society_links WHERE society_id = ?",
				Integer.class, society.getId())).isZero();
	}

	@ParameterizedTest
	@EnumSource(RoleName.class)
	void studentsAdminsAndExecutivesOfOtherSocietiesCannotReadOrEditTheProfile(RoleName role) throws Exception {
		if (role != RoleName.STUDENT) {
			assign(role, role == RoleName.EXECUTIVE ? society(SocietyStatus.APPROVED) : null);
		}
		browser.perform(get(url())).andExpect(status().isForbidden());
		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID))
				.andExpect(status().isForbidden());
		assertUnchanged();
		assertThatThrownBy(() -> profiles.update(user.getId(), society.getId(),
				new UpdateSocietyProfileRequest("Forged", null, List.of()))).isInstanceOf(NotSocietyExecutiveException.class);
	}

	@Test
	void signedOutRequestsCannotReadOrEditTheProfile() throws Exception {
		mvc.perform(get(url())).andExpect(status().isUnauthorized());
		mvc.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID))
				.andExpect(status().isUnauthorized());
		assertUnchanged();
	}

	@Test
	void missingCsrfTokenDoesNotChangeTheProfile() throws Exception {
		assign(RoleName.EXECUTIVE, society);
		browser.perform(put(url()).contentType(MediaType.APPLICATION_JSON).content(VALID))
				.andExpect(status().isForbidden()).andExpect(jsonPath("$.code").value("CSRF_INVALID"));
		assertUnchanged();
	}

	@Test
	void removingAnExecutiveAssignmentImmediatelyRevokesEditing() throws Exception {
		RoleAssignment assignment = assign(RoleName.EXECUTIVE, society);
		browser.perform(get(url())).andExpect(status().isOk());
		assignments.deleteById(assignment.getId());
		browser.perform(get(url())).andExpect(status().isForbidden());
		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID))
				.andExpect(status().isForbidden());
		assertUnchanged();
	}

	@ParameterizedTest
	@EnumSource(value = SocietyStatus.class, names = {"PENDING", "REJECTED", "SUSPENDED"})
	void profilesHiddenFromThePublicDirectoryCannotBeEdited(SocietyStatus status) throws Exception {
		society = society(status);
		assign(RoleName.EXECUTIVE, society);
		browser.perform(get(url())).andExpect(status().isNotFound());
		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(VALID))
				.andExpect(status().isNotFound());
		assertUnchanged();
	}

	@ParameterizedTest
	@MethodSource("invalidProfiles")
	void invalidProfileDataIsRejectedWithoutPartialChanges(String body) throws Exception {
		assign(RoleName.EXECUTIVE, society);
		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isBadRequest());
		assertUnchanged();
	}

	static Stream<String> invalidProfiles() {
		return Stream.of(
				VALID.replace("Updated society description", " "),
				VALID.replace("Updated society description", "x".repeat(2001)),
				VALID.replace("CULTURAL", "INVALID"),
				"{\"description\":\"Valid\",\"links\":null}",
				"{\"description\":\"Valid\"}",
				"{\"description\":\"Valid\",\"links\":[null]}",
				VALID.replace("Website", " "),
				VALID.replace("Website", "x".repeat(81)),
				VALID.replace("https://example.test/society", "https://example.test/" + "x".repeat(2048)),
				"{\"description\":\"Valid\",\"links\":[" + String.join(",", java.util.Collections.nCopies(6,
						"{\"label\":\"Website\",\"url\":\"https://example.test\"}")) + "]}");
	}

	@ParameterizedTest
	@ValueSource(strings = {"javascript:alert(1)", "data:text/html,test", "/relative", "//example.test",
			"https://user:secret@example.test", "https://", "https://bad_host.test", "https://example.test:65536",
			"https://example.test\\evil", "https://example.test/\nheader", "https://example.test/\u0085"})
	void unsafeLinksAreRejectedWithoutChangingTheProfile(String url) throws Exception {
		assign(RoleName.EXECUTIVE, society);
		String escaped = url.replace("\\", "\\\\").replace("\n", "\\n");
		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content(VALID.replace("https://example.test/society", escaped))).andExpect(status().isBadRequest());
		assertUnchanged();
	}

	@Test
	void concurrentWholeProfileReplacementsKeepOneCoherentResult() throws Exception {
		assign(RoleName.EXECUTIVE, society);
		save(VALID);
		var first = new UpdateSocietyProfileRequest("First replacement", SocietyCategory.SPORT,
				List.of(new SocietyLinkRequest("First", "https://first.example.test")));
		var second = new UpdateSocietyProfileRequest("Second replacement", SocietyCategory.FAITH,
				List.of(new SocietyLinkRequest("Second", "https://second.example.test"),
						new SocietyLinkRequest("Second extra", "https://extra.example.test")));
		CountDownLatch ready = new CountDownLatch(2);
		CountDownLatch start = new CountDownLatch(1);
		try (var executor = Executors.newFixedThreadPool(2)) {
			var futures = Stream.of(first, second).map(request -> executor.submit(() -> {
				ready.countDown();
				assertThat(start.await(10, TimeUnit.SECONDS)).isTrue();
				return profiles.update(user.getId(), society.getId(), request);
			})).toList();
			assertThat(ready.await(10, TimeUnit.SECONDS)).isTrue();
			start.countDown();
			assertThat(futures.get(0).get(15, TimeUnit.SECONDS).description()).isEqualTo(first.description());
			assertThat(futures.get(1).get(15, TimeUnit.SECONDS).description()).isEqualTo(second.description());
		}
		var actual = profiles.get(user.getId(), society.getId());
		var expected = actual.description().equals(first.description()) ? first : second;
		assertThat(actual.category()).isEqualTo(expected.category());
		assertThat(actual.links().stream().map(link -> link.url()).toList())
				.containsExactlyElementsOf(expected.links().stream().map(link -> link.url()).toList());
	}

	private RoleAssignment assign(RoleName role, Society target) {
		Role stored = roles.findById(role).orElseGet(() -> roles.save(new Role(role)));
		return assignments.save(new RoleAssignment(user, stored, target));
	}

	private Society society(SocietyStatus status) {
		String slug = "profile-" + UUID.randomUUID();
		return societies.save(new Society(slug, slug, "Original description", SocietyCategory.SPECIAL_INTEREST, status));
	}

	private String url() {
		return "/executive/societies/" + society.getId() + "/profile";
	}

	private void save(String body) throws Exception {
		browser.perform(put(url()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
				.andExpect(status().isOk());
	}

	private void assertUnchanged() {
		assertThat(jdbc.queryForObject("SELECT description FROM societies WHERE id = ?", String.class, society.getId()))
				.isEqualTo("Original description");
		assertThat(jdbc.queryForObject("SELECT category FROM societies WHERE id = ?", String.class, society.getId()))
				.isEqualTo("SPECIAL_INTEREST");
		assertThat(jdbc.queryForObject("SELECT count(*) FROM society_links WHERE society_id = ?", Integer.class, society.getId()))
				.isZero();
	}
}
