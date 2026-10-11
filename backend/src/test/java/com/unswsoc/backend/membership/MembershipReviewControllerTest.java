package com.unswsoc.backend.membership;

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
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.TestingAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@WebMvcTest(MembershipReviewController.class)
class MembershipReviewControllerTest {

	private static final long EXEC = 100L;

	/** Same shape as the session principal: the controller only reads userId(). */
	record Principal(Long userId) {}

	@Autowired
	private MockMvc mvc;

	@MockitoBean
	private MembershipReviewService reviews;

	@Test
	void listsPendingApplicationsWithDisplayNameAndDateOnly() throws Exception {
		MembershipApplication application = mock(MembershipApplication.class);
		when(application.getId()).thenReturn(7L);
		when(application.getApplicantDisplayName()).thenReturn("Jamie Chen");
		when(application.getAppliedAt()).thenReturn(Instant.parse("2026-10-10T09:30:00Z"));
		when(reviews.pendingApplications(EXEC, 1L)).thenReturn(List.of(application));

		mvc.perform(get("/societies/1/applications").with(asExec()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.length()").value(1))
				.andExpect(jsonPath("$[0].applicationId").value(7))
				.andExpect(jsonPath("$[0].displayName").value("Jamie Chen"))
				.andExpect(jsonPath("$[0].appliedAt").value("2026-10-10T09:30:00Z"))
				.andExpect(jsonPath("$[0].length()").value(3));
	}

	@Test
	void approveReturnsTheNewMembership() throws Exception {
		Instant expiresAt = Instant.parse("2027-10-12T02:00:00Z");
		Membership membership = mock(Membership.class);
		when(membership.getId()).thenReturn(30L);
		when(membership.getUserId()).thenReturn(10L);
		when(membership.getRole()).thenReturn(MembershipRole.MEMBER);
		when(membership.getExpiresAt()).thenReturn(expiresAt);
		when(reviews.approve(EXEC, 1L, 7L)).thenReturn(membership);

		mvc.perform(post("/societies/1/applications/7/approve").with(asExec()).with(csrf()))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.membershipId").value(30))
				.andExpect(jsonPath("$.userId").value(10))
				.andExpect(jsonPath("$.role").value("MEMBER"))
				.andExpect(jsonPath("$.expiresAt").value("2027-10-12T02:00:00Z"));
	}

	@Test
	void rejectReturnsNoContent() throws Exception {
		mvc.perform(post("/societies/1/applications/7/reject").with(asExec()).with(csrf()))
				.andExpect(status().isNoContent());

		verify(reviews).reject(EXEC, 1L, 7L);
	}

	@Test
	void nonExecutiveIsForbidden() throws Exception {
		when(reviews.pendingApplications(EXEC, 2L)).thenThrow(new AccessDeniedException("not an executive"));

		mvc.perform(get("/societies/2/applications").with(asExec()))
				.andExpect(status().isForbidden());
	}

	@Test
	void unknownApplicationIsNotFound() throws Exception {
		doThrow(new ApplicationNotFoundException(7L)).when(reviews).reject(EXEC, 1L, 7L);

		mvc.perform(post("/societies/1/applications/7/reject").with(asExec()).with(csrf()))
				.andExpect(status().isNotFound());
	}

	@Test
	void alreadyDecidedApplicationIsConflict() throws Exception {
		when(reviews.approve(EXEC, 1L, 7L))
				.thenThrow(new ApplicationAlreadyDecidedException(7L, ApplicationStatus.REJECTED));

		mvc.perform(post("/societies/1/applications/7/approve").with(asExec()).with(csrf()))
				.andExpect(status().isConflict());
	}

	@Test
	void applicationDecidedConcurrentlyIsConflict() throws Exception {
		when(reviews.approve(EXEC, 1L, 7L))
				.thenThrow(new ObjectOptimisticLockingFailureException(MembershipApplication.class, 7L));

		mvc.perform(post("/societies/1/applications/7/approve").with(asExec()).with(csrf()))
				.andExpect(status().isConflict());
	}

	@Test
	void decisionWithoutCsrfTokenIsRejected() throws Exception {
		mvc.perform(post("/societies/1/applications/7/approve").with(asExec()))
				.andExpect(status().isForbidden());

		verifyNoInteractions(reviews);
	}

	@Test
	void signedOutRequestNeverReachesTheService() throws Exception {
		MvcResult result = mvc.perform(get("/societies/1/applications")).andReturn();

		assertThat(result.getResponse().getStatus()).isBetween(300, 499);
		verifyNoInteractions(reviews);
	}

	private static RequestPostProcessor asExec() {
		Authentication auth = new TestingAuthenticationToken(new Principal(EXEC), null, "ROLE_USER");
		return authentication(auth);
	}
}
