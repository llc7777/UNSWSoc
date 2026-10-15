package com.unswsoc.backend.controller;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.dto.ExecutiveSocietyResponse;
import com.unswsoc.backend.service.MembershipReviewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(ExecutiveSocietyController.class)
class ExecutiveSocietyControllerTests {

	private static final UUID EXEC = UUID.fromString("00000000-0000-0000-0000-000000000100");
	private static final UUID CHESS = UUID.fromString("00000000-0000-0000-0000-000000000001");

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private MembershipReviewService reviews;

	@Test
	void listsTheCallersSocietiesWithPendingCounts() throws Exception {
		when(reviews.executiveSocieties(EXEC)).thenReturn(List.of(new ExecutiveSocietyResponse(CHESS, "Chess Society", 2)));

		mvc.perform(get("/executive/societies")
						.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].societyId").value(CHESS.toString()))
				.andExpect(jsonPath("$[0].name").value("Chess Society"))
				.andExpect(jsonPath("$[0].pendingApplications").value(2));
	}

	@Test
	void signedOutRequestNeverReachesTheService() throws Exception {
		mvc.perform(get("/executive/societies")).andExpect(status().is4xxClientError());

		verifyNoInteractions(reviews);
	}
}
