package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.EventRegistrationRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * Society events through HTTP, signed in for real: only this society's executives can create, edit or cancel
 * its events, a refusal says why, and nothing is changed by one.
 */
@SpringBootTest(properties = "app.seed.enabled=false")
@AutoConfigureMockMvc
class EventControllerTests {

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;
	@Autowired EventRepository events;
	@Autowired EventRegistrationRepository registrations;

	private RedisTestBrowser browser;
	private User user;
	private Society society;

	@BeforeEach
	void signedInStudent() throws Exception {
		browser = new RedisTestBrowser(mvc, sessions);
		String zid = "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
		String started = browser.perform(post("/auth/signin/start").with(csrf()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(started, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		browser.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + requestId + "\"}")).andExpect(status().isOk());
		user = users.findByStudentId(zid).orElseThrow();
		society = society();
	}

	private Society society() {
		return societies.save(new Society("ev-" + UUID.randomUUID(), "Events Society", "Test", SocietyStatus.APPROVED));
	}

	private void makeExecutiveOf(Society of) {
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(user, role, of));
	}

	private Event existingEvent(EventEligibility eligibility) {
		Instant starts = Instant.now().plus(3, ChronoUnit.DAYS);
		return events.save(new Event("ev-" + UUID.randomUUID(), society, "Build Night", "", "Ainsworth J17", starts,
				starts.plus(2, ChronoUnit.HOURS), 40, eligibility, EventStatus.PUBLISHED));
	}

	private static String body(String title, int capacity, String eligibility, Instant starts, Instant ends) {
		return """
				{"title":"%s","location":"Ainsworth J17, Room 203","startsAt":"%s","endsAt":"%s",
				 "capacity":%d,"eligibility":"%s"}
				""".formatted(title, starts, ends, capacity, eligibility);
	}

	private static String validBody(String title) {
		Instant starts = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		return body(title, 40, "MEMBERS_ONLY", starts, starts.plus(3, ChronoUnit.HOURS));
	}

	private String events() {
		return "/societies/" + society.getId() + "/events";
	}

	private ResultActions send(org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
			String json) throws Exception {
		return browser.perform(request.with(csrf()).contentType(MediaType.APPLICATION_JSON).content(json));
	}

	@Test
	void executiveCreatesEditsAndCancelsAnEvent() throws Exception {
		makeExecutiveOf(society);

		String created = send(post(events()), validBody("Robotics Build Night"))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.status").value("PUBLISHED"))
				.andExpect(jsonPath("$.capacity").value(40))
				.andReturn().getResponse().getContentAsString();
		String eventId = JsonPath.read(created, "$.eventId");

		send(put(events() + "/" + eventId), validBody("Build Night (moved)"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.title").value("Build Night (moved)"))
				.andExpect(jsonPath("$.changedAt").isNotEmpty());
		browser.perform(post(events() + "/" + eventId + "/cancel").with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("CANCELLED"));

		browser.perform(get(events())).andExpect(status().isOk())
				.andExpect(jsonPath("$[0].title").value("Build Night (moved)"))
				.andExpect(jsonPath("$[0].status").value("CANCELLED"));
	}

	@Test
	void studentIsToldTheyAreNotAnExecutiveAndNothingChanges() throws Exception {
		Event event = existingEvent(EventEligibility.MEMBERS_ONLY);

		send(post(events()), validBody("Sneaky event")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"));
		send(put(events() + "/" + event.getId()), validBody("Renamed")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"));
		browser.perform(post(events() + "/" + event.getId() + "/cancel").with(csrf()))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"));

		assertThat(events.findAllBySocietyId(society.getId())).hasSize(1);
		Event unchanged = events.findById(event.getId()).orElseThrow();
		assertThat(unchanged.getTitle()).isEqualTo("Build Night");
		assertThat(unchanged.getStatus()).isEqualTo(EventStatus.PUBLISHED);
	}

	@Test
	void executiveOfAnotherSocietyCannotChangeThisSocietysEvents() throws Exception {
		makeExecutiveOf(society());
		Event event = existingEvent(EventEligibility.MEMBERS_ONLY);

		send(post(events()), validBody("Not mine")).andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_SOCIETY_EXECUTIVE"));
		browser.perform(post(events() + "/" + event.getId() + "/cancel").with(csrf()))
				.andExpect(status().isForbidden());

		assertThat(events.findAllBySocietyId(society.getId())).hasSize(1);
		assertThat(events.findById(event.getId()).orElseThrow().getStatus()).isEqualTo(EventStatus.PUBLISHED);
	}

	@Test
	void signedOutCallerGets401() throws Exception {
		mvc.perform(post(events()).with(csrf()).contentType(MediaType.APPLICATION_JSON).content(validBody("x")))
				.andExpect(status().isUnauthorized());
		mvc.perform(get(events())).andExpect(status().isUnauthorized());

		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	@Test
	void invalidEventsAreRefusedWith400AndNotSaved() throws Exception {
		makeExecutiveOf(society);
		Instant starts = Instant.now().plus(3, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);
		Instant past = Instant.now().minus(1, ChronoUnit.DAYS).truncatedTo(ChronoUnit.SECONDS);

		for (String invalid : new String[] {
				body("", 40, "MEMBERS_ONLY", starts, starts.plus(1, ChronoUnit.HOURS)),
				body("No places", 0, "MEMBERS_ONLY", starts, starts.plus(1, ChronoUnit.HOURS)),
				body("Too many", 10_001, "MEMBERS_ONLY", starts, starts.plus(1, ChronoUnit.HOURS)),
				body("Backwards", 40, "MEMBERS_ONLY", starts, starts.minus(1, ChronoUnit.HOURS)),
				body("Already over", 40, "MEMBERS_ONLY", past, past.plus(1, ChronoUnit.HOURS)),
				body("Who", 40, "EVERYONE", starts, starts.plus(1, ChronoUnit.HOURS))}) {
			send(post(events()), invalid).andExpect(status().isBadRequest());
		}

		assertThat(events.findAllBySocietyId(society.getId())).isEmpty();
	}

	@Test
	void makingAnEventMembersOnlyWithNonMembersRegisteredSaysWhy() throws Exception {
		makeExecutiveOf(society);
		Event open = existingEvent(EventEligibility.ALL_STUDENTS);
		User guest = users.save(new User("Guest", "guest-" + UUID.randomUUID() + "@example.test", UserStatus.ACTIVE));
		registrations.save(new EventRegistration(guest, open, EventRegistrationStatus.REGISTERED, Instant.now()));

		send(put(events() + "/" + open.getId()), body("Build Night", 40, "MEMBERS_ONLY", open.getStartsAt(),
				open.getEndsAt()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EVENT_HAS_NON_MEMBERS"));

		assertThat(events.findById(open.getId()).orElseThrow().getEligibility()).isEqualTo(EventEligibility.ALL_STUDENTS);
	}

	@Test
	void aStudentRegistersForAnOpenEventButNotAMembersOnlyOne() throws Exception {
		Event open = existingEvent(EventEligibility.ALL_STUDENTS);
		Event membersOnly = existingEvent(EventEligibility.MEMBERS_ONLY);

		browser.perform(post(events() + "/" + open.getId() + "/registrations").with(csrf()))
				.andExpect(status().isCreated())
				.andExpect(jsonPath("$.registeredCount").value(1));
		browser.perform(post(events() + "/" + membersOnly.getId() + "/registrations").with(csrf()))
				.andExpect(status().isForbidden())
				.andExpect(jsonPath("$.code").value("NOT_ACTIVE_MEMBER"));
		browser.perform(get("/me/events")).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].eventId").value(open.getId().toString()));
	}

	@Test
	void eachRefusedRegistrationSaysWhy() throws Exception {
		Event open = existingEvent(EventEligibility.ALL_STUDENTS);
		browser.perform(post(events() + "/" + open.getId() + "/registrations").with(csrf()))
				.andExpect(status().isCreated());
		browser.perform(post(events() + "/" + open.getId() + "/registrations").with(csrf()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("ALREADY_REGISTERED"));

		Instant starts = Instant.now().plus(3, ChronoUnit.DAYS);
		Event full = events.save(new Event("ev-" + UUID.randomUUID(), society, "One place", "", "J17", starts,
				starts.plus(2, ChronoUnit.HOURS), 1, EventEligibility.ALL_STUDENTS, EventStatus.PUBLISHED));
		User guest = users.save(new User("Guest", "guest-" + UUID.randomUUID() + "@example.test", UserStatus.ACTIVE));
		registrations.save(new EventRegistration(guest, full, EventRegistrationStatus.REGISTERED, Instant.now()));
		browser.perform(post(events() + "/" + full.getId() + "/registrations").with(csrf()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EVENT_FULL"));

		Event cancelled = events.save(new Event("ev-" + UUID.randomUUID(), society, "Called off", "", "J17", starts,
				starts.plus(2, ChronoUnit.HOURS), 40, EventEligibility.ALL_STUDENTS, EventStatus.CANCELLED));
		browser.perform(post(events() + "/" + cancelled.getId() + "/registrations").with(csrf()))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("EVENT_CLOSED"));
	}

	@Test
	void aStudentCancelsTheirRegistrationAndTheEventLeavesTheirDashboard() throws Exception {
		Event open = existingEvent(EventEligibility.ALL_STUDENTS);
		browser.perform(post(events() + "/" + open.getId() + "/registrations").with(csrf()))
				.andExpect(status().isCreated());

		browser.perform(post(events() + "/" + open.getId() + "/registration/cancel").with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.registeredCount").value(0));
		browser.perform(get("/me/events")).andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(0));

		Event other = existingEvent(EventEligibility.ALL_STUDENTS);
		browser.perform(post(events() + "/" + other.getId() + "/registration/cancel").with(csrf()))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("NOT_REGISTERED"));
	}
}
