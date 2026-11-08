package com.unswsoc.backend.controller;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.unswsoc.backend.vc.PresentationProfile;
import com.unswsoc.backend.vc.PresentationResult;
import com.unswsoc.backend.vc.SimulatedVcPlatformClient;
import com.unswsoc.backend.vc.VcRequestStore;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/** Through the real security setup: the wallet is used before anyone is signed in. */
@SpringBootTest(properties = "app.seed.enabled=false")
@AutoConfigureMockMvc
class SimulatedWalletControllerTests {

	@Autowired
	private MockMvc mvc;

	@Autowired
	private SimulatedVcPlatformClient wallet;

	@Autowired
	private VcRequestStore requests;

	@Test
	void signedOutStudentCanShareAValidCredential() throws Exception {
		String requestId = startSignIn();
		String studentId = "opaque_" + "Ab9".repeat(12) + "X";

		present(requestId, "{\"outcome\":\"VALID\",\"studentId\":\"" + studentId + "\"}").andExpect(status().isNoContent());

		PresentationResult result = wallet.fetchResult(requestId);
		assertThat(result.isValid()).isTrue();
		assertThat(result.simulated()).isTrue();
		assertThat(result.claims().studentId()).isEqualTo(studentId);
	}

	@Test
	void anyRefusalCanBeSimulated() throws Exception {
		String requestId = startSignIn();

		present(requestId, "{\"outcome\":\"REVOKED\"}").andExpect(status().isNoContent());

		assertThat(wallet.fetchResult(requestId).isValid()).isFalse();
	}

	@Test
	void unknownRequestIsNotFound() throws Exception {
		present("not-a-request", "{\"outcome\":\"VALID\",\"studentId\":\"z1234567\"}")
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.status").value(404))
				.andExpect(jsonPath("$.code").value("NOT_FOUND"))
				.andExpect(jsonPath("$.message").value("Credential request not found"))
				.andExpect(jsonPath("$.requestId").isNotEmpty())
				.andExpect(jsonPath("$.detail").doesNotExist());
	}

	@Test
	void requestCanOnlyBeAnsweredOnce() throws Exception {
		String requestId = startSignIn();
		present(requestId, "{\"outcome\":\"EXPIRED\"}").andExpect(status().isNoContent());

		present(requestId, "{\"outcome\":\"VALID\",\"studentId\":\"z1234567\"}")
				.andExpect(status().isConflict())
				.andExpect(jsonPath("$.status").value(409))
				.andExpect(jsonPath("$.code").value("CONFLICT"))
				.andExpect(jsonPath("$.message").value("Credential request has expired or was already answered"))
				.andExpect(jsonPath("$.requestId").isNotEmpty())
				.andExpect(jsonPath("$.detail").doesNotExist());
	}

	@Test
	void firstWalletAnswerDuringAnUnansweredPollIsAcceptedWithoutChangingOwnership() throws Exception {
		String requestId = startSignIn();
		var poll = requests.claim(requestId, Instant.now(), Duration.ofSeconds(30));
		assertThat(poll.state()).isEqualTo(VcRequestStore.State.CLAIMED);
		assertThat(poll.request().outcome()).isNull();

		// Keep the poll's lease open while the wallet submits through the real HTTP boundary.
		present(requestId, "{\"outcome\":\"VALID\",\"studentId\":\"z1234567\"}").andExpect(status().isNoContent());
		present(requestId, "{\"outcome\":\"REVOKED\"}").andExpect(status().isConflict());
		assertThat(requests.release(requestId, "another-worker", Instant.now())).isFalse();
		assertThat(requests.release(requestId, poll.owner(), Instant.now())).isTrue();
		assertThat(requests.complete(requestId, poll.owner(), Instant.now())).isFalse();

		PresentationResult result = wallet.fetchResult(requestId);
		assertThat(result.isValid()).isTrue();
		assertThat(result.claims().studentId()).isEqualTo("z1234567");
		assertThat(wallet.fetchResult(requestId).reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
	}

	@Test
	void walletAnswerAfterAPollLeaseExpiresIsStillRejected() throws Exception {
		String requestId = startSignIn();
		var poll = requests.claim(requestId, Instant.now().minusSeconds(31), Duration.ofSeconds(30));
		assertThat(poll.state()).isEqualTo(VcRequestStore.State.CLAIMED);

		present(requestId, "{\"outcome\":\"VALID\",\"studentId\":\"z1234567\"}").andExpect(status().isConflict());
		assertThat(requests.complete(requestId, poll.owner(), Instant.now())).isFalse();
		assertThat(requests.claim(requestId, Instant.now(), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.UNCERTAIN);
	}

	@Test
	void validSignInNeedsAnExactBoundedIdentifier() throws Exception {
		String requestId = startSignIn();

		present(requestId, "{\"outcome\":\"VALID\"}")
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.status").value(400))
				.andExpect(jsonPath("$.code").value("BAD_REQUEST"))
				.andExpect(jsonPath("$.message").value("A valid student identifier is required for a successful sign-in"))
				.andExpect(jsonPath("$.requestId").isNotEmpty())
				.andExpect(jsonPath("$.detail").doesNotExist());
		present(requestId, "{\"outcome\":\"VALID\",\"studentId\":\" leading\"}").andExpect(status().isBadRequest());
	}

	@Test
	void walletErrorsNeverExposeInternalExceptionMessages() {
		String secret = "secret credential payload and student identifier";
		var controller = new SimulatedWalletController(wallet);

		assertThat(controller.unknownRequest(new java.util.NoSuchElementException(secret)).getBody().message())
				.isEqualTo("Credential request not found").doesNotContain(secret);
		assertThat(controller.alreadyAnsweredOrExpired(new IllegalStateException(secret)).getBody().message())
				.isEqualTo("Credential request has expired or was already answered").doesNotContain(secret);
		assertThat(controller.missingStudentId(new IllegalArgumentException(secret)).getBody().message())
				.isEqualTo("A valid student identifier is required for a successful sign-in").doesNotContain(secret);
	}

	private String startSignIn() {
		return wallet.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "test").requestId();
	}

	private ResultActions present(String requestId, String body) throws Exception {
		return mvc.perform(post("/simulated-wallet/" + requestId).contentType(MediaType.APPLICATION_JSON).content(body));
	}
}
