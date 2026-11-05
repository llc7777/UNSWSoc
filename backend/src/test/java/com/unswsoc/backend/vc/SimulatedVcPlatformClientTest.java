package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.NoSuchElementException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class SimulatedVcPlatformClientTest {

	private final MutableClock clock = new MutableClock(Instant.parse("2026-10-10T00:00:00Z"));
	private final SimulatedVcPlatformClient client = new SimulatedVcPlatformClient(clock, new TestVcRequestStore());

	@Test
	void startedRequestIsLabelledSimulatedAndExpiresAfterTwoMinutes() {
		PresentationRequest request = client.startPresentation(PresentationProfile.STUDENT_SIGN_IN, "Student sign-in");

		assertThat(request.simulated()).isTrue();
		assertThat(request.walletUri().getScheme()).isEqualTo("unswsoc-simulated-wallet");
		assertThat(request.expiresAt()).isEqualTo(clock.instant().plus(Duration.ofSeconds(120)));
	}

	@Test
	void resultIsPendingUntilTheWalletAnswers() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);

		assertThat(client.fetchResult(id).status()).isEqualTo(PresentationStatus.PENDING);
	}

	@Test
	void validSignInDisclosesTheStudentId() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);
		client.present(id, SimulatedOutcome.VALID, "z1234567");

		PresentationResult result = client.fetchResult(id);

		assertThat(result.isValid()).isTrue();
		assertThat(result.simulated()).isTrue();
		assertThat(result.claims()).isEqualTo(new VerifiedClaims("unsw", "z1234567"));
	}

	@Test
	void eligibilityCheckNeverDisclosesTheStudentId() {
		String id = start(PresentationProfile.STUDENT_ELIGIBILITY);
		client.present(id, SimulatedOutcome.VALID, null);

		assertThat(client.fetchResult(id).claims().studentId()).isNull();
	}

	@ParameterizedTest
	@CsvSource({
		"EXPIRED, EXPIRED",
		"REVOKED, REVOKED",
		"TAMPERED, INVALID",
		"NOT_ENROLLED, INVALID",
		"UNTRUSTED_ISSUER, UNTRUSTED_ISSUER",
		"TIMED_OUT, TIMED_OUT",
		"SERVICE_OUTAGE, FAILED"
	})
	void eachFailureCanBeSimulatedAndIsLabelled(SimulatedOutcome outcome, PresentationStatus expected) {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);
		client.present(id, outcome, "z1234567");

		PresentationResult result = client.fetchResult(id);

		assertThat(result.status()).isEqualTo(expected);
		assertThat(result.claims()).isNull();
		assertThat(result.reasonCode()).isNotBlank();
		assertThat(result.simulated()).isTrue();
	}

	@Test
	void unansweredRequestTimesOut() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);
		clock.advance(Duration.ofSeconds(121));

		assertThat(client.fetchResult(id).status()).isEqualTo(PresentationStatus.TIMED_OUT);
	}

	@Test
	void walletCannotAnswerAfterExpiry() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);
		clock.advance(Duration.ofSeconds(120));

		assertThatThrownBy(() -> client.present(id, SimulatedOutcome.VALID, "z1234567"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void finalResultCannotBeReplayed() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);
		client.present(id, SimulatedOutcome.VALID, "z1234567");
		client.fetchResult(id);

		PresentationResult replay = client.fetchResult(id);

		assertThat(replay.status()).isEqualTo(PresentationStatus.INVALID);
		assertThat(replay.reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
	}

	@Test
	void requestCanOnlyBeAnsweredOnce() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);
		client.present(id, SimulatedOutcome.REVOKED, "z1234567");

		assertThatThrownBy(() -> client.present(id, SimulatedOutcome.VALID, "z1234567"))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void invalidSignInIdentifiersAreRejectedWithoutAnswering() {
		String id = start(PresentationProfile.STUDENT_SIGN_IN);

		for (String invalid : new String[] {" ", " leading", "trailing ", "x".repeat(129)}) {
			assertThatThrownBy(() -> client.present(id, SimulatedOutcome.VALID, invalid))
					.isInstanceOf(IllegalArgumentException.class);
		}
		assertThat(client.fetchResult(id).status()).isEqualTo(PresentationStatus.PENDING);
	}

	@Test
	void unknownRequestIsInvalid() {
		assertThat(client.fetchResult("not-a-request").status()).isEqualTo(PresentationStatus.INVALID);
		assertThatThrownBy(() -> client.present("not-a-request", SimulatedOutcome.VALID, "z1234567"))
				.isInstanceOf(NoSuchElementException.class);
	}

	private String start(PresentationProfile profile) {
		return client.startPresentation(profile, "test").requestId();
	}

	private static final class MutableClock extends Clock {

		private Instant now;

		MutableClock(Instant now) {
			this.now = now;
		}

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}
	}
}
