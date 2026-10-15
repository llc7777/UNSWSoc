package com.unswsoc.backend.controller;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.service.MembershipReviewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@WebMvcTest(SocietyMembersController.class)
class SocietyMembersControllerTests {

	private static final UUID EXEC = UUID.fromString("00000000-0000-0000-0000-000000000100");
	private static final UUID SOCIETY = UUID.fromString("00000000-0000-0000-0000-000000000001");

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private MembershipReviewService reviews;

	@Test
	void listsMembersWithNameJoinDateAndMembership() throws Exception {
		User user = mock(User.class);
		when(user.getDisplayName()).thenReturn("Alex N.");
		Membership membership = mock(Membership.class);
		when(membership.getId()).thenReturn(UUID.fromString("00000000-0000-0000-0000-000000000030"));
		when(membership.getUser()).thenReturn(user);
		when(membership.getJoinedAt()).thenReturn(Instant.parse("2026-10-02T01:00:00Z"));
		when(membership.getExpiresAt()).thenReturn(Instant.parse("2026-12-31T12:59:59Z"));
		when(membership.getStatus()).thenReturn(MembershipStatus.ACTIVE);
		when(reviews.members(EXEC, SOCIETY)).thenReturn(List.of(membership));

		mvc.perform(get("/societies/" + SOCIETY + "/members")
						.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE"))))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$[0].displayName").value("Alex N."))
				.andExpect(jsonPath("$[0].joinedAt").value("2026-10-02T01:00:00Z"))
				.andExpect(jsonPath("$[0].expiresAt").value("2026-12-31T12:59:59Z"))
				.andExpect(jsonPath("$[0].status").value("ACTIVE"))
				.andExpect(jsonPath("$[0].length()").value(5));
	}

	@Test
	void signedOutRequestNeverReachesTheService() throws Exception {
		mvc.perform(get("/societies/" + SOCIETY + "/members")).andExpect(status().is4xxClientError());

		verifyNoInteractions(reviews);
	}
}
