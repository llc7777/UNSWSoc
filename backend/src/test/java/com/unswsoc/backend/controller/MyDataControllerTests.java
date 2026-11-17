package com.unswsoc.backend.controller;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.jayway.jsonpath.JsonPath;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.vc.SimulatedOutcome;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.session.SessionRepository;
import org.springframework.test.web.servlet.MockMvc;

/** A signed-in student sees what the portal stores about their own account, and nobody else's. */
@SpringBootTest(properties = "app.seed.enabled=false")
@AutoConfigureMockMvc
class MyDataControllerTests {

	@Autowired MockMvc mvc;
	@Autowired SessionRepository<?> sessions;
	@Autowired SimulatedVcPlatformClient wallet;
	@Autowired UserRepository users;
	@Autowired RoleRepository roles;
	@Autowired RoleAssignmentRepository assignments;
	@Autowired SocietyRepository societies;

	@Test
	void showsTheSignedInAccountsOwnStoredDetails() throws Exception {
		String zid = zid();
		RedisTestBrowser browser = signedIn(zid);
		User user = users.findByStudentId(zid).orElseThrow();
		Society society = societies.save(new Society("data-" + UUID.randomUUID(), "Data Society", "Test",
				SocietyStatus.APPROVED));
		Role executive = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(user, executive, society));

		browser.perform(get("/me/data"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.account.studentIdentifier").value(zid))
				.andExpect(jsonPath("$.account.displayName").value(User.PLACEHOLDER_DISPLAY_NAME))
				.andExpect(jsonPath("$.account.status").value("ACTIVE"))
				// Sign-in only stores an undeliverable placeholder address, which is not the student's email
				.andExpect(jsonPath("$.account.email").doesNotExist())
				.andExpect(jsonPath("$.roles[?(@.role == 'EXECUTIVE')].societyName").value(contains("Data Society")))
				.andExpect(jsonPath("$.records", hasSize(9)))
				// Signing in is itself recorded: one check result and one check log entry, nothing else
				.andExpect(jsonPath("$.records[?(@.kind == 'CREDENTIAL_RESULTS')].count").value(contains(1)))
				.andExpect(jsonPath("$.records[?(@.kind == 'CREDENTIAL_CHECK_LOG')].count").value(contains(1)))
				.andExpect(jsonPath("$.records[?(@.kind != 'CREDENTIAL_RESULTS' && @.kind != 'CREDENTIAL_CHECK_LOG')].count")
						.value(everyItem(is(0))));
	}

	@Test
	void eachStudentOnlySeesTheirOwnAccount() throws Exception {
		String first = zid();
		String second = zid();
		RedisTestBrowser firstBrowser = signedIn(first);
		RedisTestBrowser secondBrowser = signedIn(second);

		firstBrowser.perform(get("/me/data")).andExpect(jsonPath("$.account.studentIdentifier").value(first));
		secondBrowser.perform(get("/me/data")).andExpect(jsonPath("$.account.studentIdentifier").value(second));
	}

	@Test
	void signedOutCallerGets401() throws Exception {
		mvc.perform(get("/me/data")).andExpect(status().isUnauthorized());
	}

	private RedisTestBrowser signedIn(String zid) throws Exception {
		RedisTestBrowser browser = new RedisTestBrowser(mvc, sessions);
		String started = browser.perform(post("/auth/signin/start").with(csrf()))
				.andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
		String requestId = JsonPath.read(started, "$.requestId");
		wallet.present(requestId, SimulatedOutcome.VALID, zid);
		browser.perform(post("/auth/signin/result").with(csrf()).contentType(MediaType.APPLICATION_JSON)
				.content("{\"requestId\":\"" + requestId + "\"}")).andExpect(status().isOk());
		return browser;
	}

	private static String zid() {
		return "z" + ThreadLocalRandom.current().nextInt(1_000_000, 9_999_999);
	}
}
