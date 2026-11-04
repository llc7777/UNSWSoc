package com.unswsoc.backend.controller;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.config.SessionUser;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.LastPresidentException;
import com.unswsoc.backend.exception.MembershipAlreadyRevokedException;
import com.unswsoc.backend.service.MembershipReviewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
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
				.andExpect(jsonPath("$[0].revokedAt").doesNotExist())
				.andExpect(jsonPath("$[0].length()").value(7));
	}

	@Test
	void revokingReturnsTheMemberWithTheRevocationRecord() throws Exception {
		User user = mock(User.class);
		when(user.getDisplayName()).thenReturn("Alex N.");
		Membership membership = mock(Membership.class);
		UUID id = UUID.fromString("00000000-0000-0000-0000-000000000030");
		when(membership.getId()).thenReturn(id);
		when(membership.getUser()).thenReturn(user);
		when(membership.getStatus()).thenReturn(MembershipStatus.REVOKED);
		when(membership.getRevokedAt()).thenReturn(Instant.parse("2026-11-03T01:00:00Z"));
		when(membership.getRevocationReason()).thenReturn("Left the club");
		when(reviews.revoke(EXEC, SOCIETY, id, "Left the club")).thenReturn(membership);

		mvc.perform(post("/societies/" + SOCIETY + "/members/" + id + "/revoke")
						.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE")))
						.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Left the club\"}"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.status").value("REVOKED"))
				.andExpect(jsonPath("$.revokedAt").value("2026-11-03T01:00:00Z"))
				.andExpect(jsonPath("$.revocationReason").value("Left the club"));
	}

	@Test
	void aRevocationWithoutAReasonIsRejectedBeforeTheService() throws Exception {
		UUID id = UUID.fromString("00000000-0000-0000-0000-000000000030");
		for (String body : new String[] {"{}", "{\"reason\":\"\"}", "{\"reason\":\"   \"}",
				"{\"reason\":\"" + "x".repeat(501) + "\"}"}) {
			mvc.perform(post("/societies/" + SOCIETY + "/members/" + id + "/revoke")
							.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE")))
							.with(csrf()).contentType(MediaType.APPLICATION_JSON).content(body))
					.andExpect(status().isBadRequest());
		}

		verifyNoInteractions(reviews);
	}

	@Test
	void theLengthLimitAppliesToTheTrimmedReason() throws Exception {
		User user = mock(User.class);
		when(user.getDisplayName()).thenReturn("Alex N.");
		Membership membership = mock(Membership.class);
		UUID id = UUID.fromString("00000000-0000-0000-0000-000000000030");
		when(membership.getId()).thenReturn(id);
		when(membership.getUser()).thenReturn(user);
		when(membership.getStatus()).thenReturn(MembershipStatus.REVOKED);
		String reason = "x".repeat(495);
		when(reviews.revoke(EXEC, SOCIETY, id, reason)).thenReturn(membership);

		// 495 characters plus 10 trailing spaces is 505 raw, but only 495 are stored
		mvc.perform(post("/societies/" + SOCIETY + "/members/" + id + "/revoke")
						.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE")))
						.with(csrf()).contentType(MediaType.APPLICATION_JSON)
						.content("{\"reason\":\"" + reason + " ".repeat(10) + "\"}"))
				.andExpect(status().isOk());
	}

	@Test
	void revokingTheLastPresidentIsAConflictWithItsOwnCode() throws Exception {
		UUID id = UUID.fromString("00000000-0000-0000-0000-000000000030");
		when(reviews.revoke(EXEC, SOCIETY, id, "Coup")).thenThrow(new LastPresidentException());

		mvc.perform(post("/societies/" + SOCIETY + "/members/" + id + "/revoke")
						.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE")))
						.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Coup\"}"))
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.code").value("LAST_PRESIDENT"))
				.andExpect(jsonPath("$.message").value("Assign another president before revoking the last one"));
	}

	@Test
	void aMemberAlreadyRevokedIsAConflictWithoutThatCode() throws Exception {
		UUID id = UUID.fromString("00000000-0000-0000-0000-000000000030");
		when(reviews.revoke(EXEC, SOCIETY, id, "Again")).thenThrow(new MembershipAlreadyRevokedException(id));

		mvc.perform(post("/societies/" + SOCIETY + "/members/" + id + "/revoke")
						.with(authentication(new TestingAuthenticationToken(new SessionUser(EXEC), null, "ROLE_EXECUTIVE")))
						.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"Again\"}"))
				.andExpect(status().isConflict())
				.andExpect(content().string(not(containsString("LAST_PRESIDENT"))));
	}

	@Test
	void signedOutRevocationNeverReachesTheService() throws Exception {
		mvc.perform(post("/societies/" + SOCIETY + "/members/" + UUID.randomUUID() + "/revoke")
						.with(csrf()).contentType(MediaType.APPLICATION_JSON).content("{\"reason\":\"x\"}"))
				.andExpect(status().is4xxClientError());

		verifyNoInteractions(reviews);
	}

	@Test
	void signedOutRequestNeverReachesTheService() throws Exception {
		mvc.perform(get("/societies/" + SOCIETY + "/members")).andExpect(status().is4xxClientError());

		verifyNoInteractions(reviews);
	}
}
