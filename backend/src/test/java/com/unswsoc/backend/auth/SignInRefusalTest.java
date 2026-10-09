package com.unswsoc.backend.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.unswsoc.backend.common.RequestIdFilter;
import com.unswsoc.backend.credential.CredentialService;
import com.unswsoc.backend.credential.StudentClaims;
import com.unswsoc.backend.credential.VerificationOutcome;
import com.unswsoc.backend.credential.VerificationStatus;
import com.unswsoc.backend.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

@SpringBootTest
@AutoConfigureMockMvc
@ExtendWith(OutputCaptureExtension.class)
class SignInRefusalTest {

	// Distinctive values so a leak into the logs is unmistakable.
	private static final String SENTINEL_ZID = "z9999123";
	private static final String SENTINEL_NAME = "Sentinel Claimvalue";
	private static final StudentClaims CLAIMS = new StudentClaims(SENTINEL_ZID, SENTINEL_NAME);

	@Autowired MockMvc mvc;
	@Autowired UserRepository users;
	@MockitoBean CredentialService credentials;

	@ParameterizedTest(name = "{0} -> {1}")
	@CsvSource({
		"EXPIRED,          CREDENTIAL_EXPIRED",
		"REVOKED,          CREDENTIAL_REVOKED",
		"INVALID,          CREDENTIAL_INVALID",
		"UNTRUSTED_ISSUER, ISSUER_UNTRUSTED",
	})
	void refusalCreatesNoSessionOrAccount(VerificationStatus status, String code, CapturedOutput output)
			throws Exception {
		when(credentials.verify(any())).thenReturn(new VerificationOutcome(status, CLAIMS));
		long usersBefore = users.count();

		var result = mvc.perform(post("/auth/signin").with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"presentation\":\"stub\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value(code))
				.andExpect(jsonPath("$.requestId").isNotEmpty())
				.andExpect(header().exists(RequestIdFilter.HEADER))
				.andReturn();

		// No session, no account
		assertThat(result.getRequest().getSession(false)).isNull();
		assertThat(users.count()).isEqualTo(usersBefore);
		assertThat(users.findByStudentId(SENTINEL_ZID)).isEmpty();

		String requestId = result.getResponse().getHeader(RequestIdFilter.HEADER);

		// Logged with reason + request ID, and no claim values
		assertThat(output.getOut())
				.contains("event=signin_refused reason=" + code)
				.contains("requestId=" + requestId)
				.doesNotContain(SENTINEL_ZID)
				.doesNotContain(SENTINEL_NAME);
	}

	@Test
	void verifierErrorFailsClosed(CapturedOutput output) throws Exception {
		when(credentials.verify(any())).thenThrow(new IllegalStateException("status list down for " + SENTINEL_ZID));
		long usersBefore = users.count();

		var result = mvc.perform(post("/auth/signin").with(csrf())
						.contentType(MediaType.APPLICATION_JSON)
						.content("{\"presentation\":\"stub\"}"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("CREDENTIAL_UNVERIFIABLE"))
				.andReturn();

		assertThat(result.getRequest().getSession(false)).isNull();
		assertThat(users.count()).isEqualTo(usersBefore);
		assertThat(output.getOut())
				.contains("event=signin_refused reason=CREDENTIAL_UNVERIFIABLE")
				.doesNotContain(SENTINEL_ZID);
	}
}
