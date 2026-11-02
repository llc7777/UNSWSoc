package com.unswsoc.backend.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.UUID;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.exception.InvalidDisplayNameException;
import com.unswsoc.backend.service.UserService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ProfileController.class)
class ProfileControllerTests {

	private static final UUID STUDENT = UUID.fromString("00000000-0000-0000-0000-000000000200");

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private UserService users;

	private static TestingAuthenticationToken student() {
		return new TestingAuthenticationToken(new SessionUser(STUDENT), null, "ROLE_STUDENT");
	}

	@Test
	void savesTheChosenName() throws Exception {
		when(users.changeDisplayName(STUDENT, " Alex N. ")).thenReturn("Alex N.");

		mvc.perform(put("/me/display-name").with(authentication(student())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\" Alex N. \"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.displayName").value("Alex N."));
	}

	@Test
	void invalidNameIsABadRequest() throws Exception {
		when(users.changeDisplayName(STUDENT, "z1234567"))
				.thenThrow(new InvalidDisplayNameException("Display name can only use letters"));

		mvc.perform(put("/me/display-name").with(authentication(student())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"z1234567\"}"))
				.andExpect(status().isBadRequest());
	}

	@Test
	void blankNameIsABadRequest() throws Exception {
		mvc.perform(put("/me/display-name").with(authentication(student())).with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"\"}"))
				.andExpect(status().isBadRequest());

		verifyNoInteractions(users);
	}

	@Test
	void signedOutRequestNeverReachesTheService() throws Exception {
		mvc.perform(put("/me/display-name").with(csrf())
						.contentType(MediaType.APPLICATION_JSON).content("{\"displayName\":\"Alex\"}"))
				.andExpect(status().is4xxClientError());

		verifyNoInteractions(users);
	}
}
