package com.unswsoc.backend.controller;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@AutoConfigureMockMvc
class MembershipApplicationAccessTests {

	@Autowired
	private MockMvc mockMvc;

	@Test
	void signedOutStudentCannotApply() throws Exception {
		// A valid CSRF token is sent so the 401 comes from the missing sign-in, not from CSRF.
		mockMvc.perform(post("/societies/{societyId}/applications", UUID.randomUUID()).with(csrf()))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void signedOutStudentCannotListApplications() throws Exception {
		mockMvc.perform(get("/me/applications"))
				.andExpect(status().isUnauthorized());
	}

	@Test
	void signedOutStudentCannotListMemberships() throws Exception {
		mockMvc.perform(get("/me/memberships"))
				.andExpect(status().isUnauthorized());
	}
}