package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipApplication;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.exception.ApplicationAlreadyDecidedException;
import com.unswsoc.backend.exception.ApplicationNotFoundException;
import com.unswsoc.backend.service.MembershipReviewService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(MembershipReviewController.class)
class MembershipReviewControllerTests {

	private static final UUID EXEC = UUID.fromString("00000000-0000-0000-0000-000000000100");
	private static final UUID SOCIETY = UUID.fromString("00000000-0000-0000-0000-000000000001");
	private static final UUID APPLICATION = UUID.fromString("00000000-0000-0000-0000-000000000007");
	private static final String APPLICATIONS = "/societies/" + SOCIETY + "/applications";

	/** Same shape as the session principal: the controller only reads userId(). */
	record Principal(UUID userId) {}

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private MembershipReviewService reviews;

	@Test
	void listsPendingApplicationsWithDisplayNameAndDateOnly() throws Exception {
		User applicant = mock(User.class);
		when(applicant.getDisplayName()).thenReturn("Jamie Chen");
		MembershipApplication application = mock(MembershipApplication.class);
		when(application.getId()).thenReturn(APPLICATION);
		when(application.getApplicant()).thenReturn(applicant);
		when(application.getAppliedAt()).thenReturn(Instant.parse("2026-10-10T09:30:00Z"));
		when(reviews.pendingApplications(EXEC, SOCIETY)).thenReturn(List.of(application));

		mvc.perform(get(APPLICATIONS).with(asExec()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].applicationId").value(APPLICATION.toString()))
				.andExpect(jsonPath("$[0].displayName").value("Jamie Chen"))
				.andExpect(jsonPath("$[0].appliedAt").value("2026-10-10T09:30:00Z"))
				.andExpect(jsonPath("$[0].length()").value(3));
	}

	@Test
	void approveReturnsTheNewMembership() throws Exception {
		UUID membershipId = UUID.randomUUID();
		UUID applicantId = UUID.randomUUID();
		User applicant = mock(User.class);
		when(applicant.getId()).thenReturn(applicantId);
		Membership membership = mock(Membership.class);
		when(membership.getId()).thenReturn(membershipId);
		when(membership.getUser()).thenReturn(applicant);
		when(membership.getStatus()).thenReturn(MembershipStatus.ACTIVE);
		when(membership.getExpiresAt()).thenReturn(Instant.parse("2027-10-12T02:00:00Z"));
		when(reviews.approve(EXEC, SOCIETY, APPLICATION)).thenReturn(membership);

		mvc.perform(post(APPLICATIONS + "/" + APPLICATION + "/approve").with(asExec()).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.membershipId").value(membershipId.toString()))
				.andExpect(jsonPath("$.userId").value(applicantId.toString()))
				.andExpect(jsonPath("$.status").value("ACTIVE"))
				.andExpect(jsonPath("$.expiresAt").value("2027-10-12T02:00:00Z"));
	}

	@Test
	void rejectReturnsNoContent() throws Exception {
		mvc.perform(post(APPLICATIONS + "/" + APPLICATION + "/reject").with(asExec()).with(csrf()))
				.andExpect(status().isNoContent());

		verify(reviews).reject(EXEC, SOCIETY, APPLICATION);
	}

	@Test
	void nonExecutiveIsForbidden() throws Exception {
		when(reviews.pendingApplications(EXEC, SOCIETY)).thenThrow(new AccessDeniedException("not an executive"));

		mvc.perform(get(APPLICATIONS).with(asExec()))
				.andExpect(status().isForbidden());
	}

	@Test
	void unknownApplicationIsNotFound() throws Exception {
		doThrow(new ApplicationNotFoundException(APPLICATION)).when(reviews).reject(EXEC, SOCIETY, APPLICATION);

		mvc.perform(post(APPLICATIONS + "/" + APPLICATION + "/reject").with(asExec()).with(csrf()))
				.andExpect(status().isNotFound());
	}

	@Test
	void alreadyDecidedApplicationIsConflict() throws Exception {
		when(reviews.approve(EXEC, SOCIETY, APPLICATION))
				.thenThrow(new ApplicationAlreadyDecidedException(APPLICATION, ApplicationStatus.REJECTED));

		mvc.perform(post(APPLICATIONS + "/" + APPLICATION + "/approve").with(asExec()).with(csrf()))
				.andExpect(status().isConflict());
	}

	@Test
	void decisionWithoutCsrfTokenIsRejected() throws Exception {
		mvc.perform(post(APPLICATIONS + "/" + APPLICATION + "/approve").with(asExec()))
				.andExpect(status().isForbidden());

		verifyNoInteractions(reviews);
	}

	@Test
	void signedOutRequestNeverReachesTheService() throws Exception {
		MvcResult result = mvc.perform(get(APPLICATIONS)).andReturn();

		assertThat(result.getResponse().getStatus()).isBetween(300, 499);
		verifyNoInteractions(reviews);
	}

	private static RequestPostProcessor asExec() {
		return authentication(new TestingAuthenticationToken(new Principal(EXEC), null, "ROLE_STUDENT"));
	}
}
