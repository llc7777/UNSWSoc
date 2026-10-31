package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import org.junit.jupiter.api.Test;

class TestVcRequestStoreTest {

	private final Instant now = Instant.parse("2026-10-29T00:00:00Z");
	private final TestVcRequestStore store = new TestVcRequestStore();

	@Test
	void walletCanAnswerDuringAnUnansweredPollWithoutChangingItsOwner() {
		createSimulated();
		var poll = store.claim("request", now, Duration.ofSeconds(30));
		assertThat(poll.request().outcome()).isNull();

		store.answer("request", SimulatedOutcome.VALID, "z1234567", now.plusSeconds(1));

		assertThat(store.claim("request", now.plusSeconds(1), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.BUSY);
		assertThatThrownBy(() -> store.answer("request", SimulatedOutcome.REVOKED, null, now.plusSeconds(1)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(store.release("request", "another-worker", now.plusSeconds(1))).isFalse();
		assertThat(store.release("request", poll.owner(), now.plusSeconds(2))).isTrue();
		assertThat(store.complete("request", poll.owner(), now.plusSeconds(2))).isFalse();
		var answered = store.claim("request", now.plusSeconds(2), Duration.ofSeconds(30));
		assertThat(answered.request().startedAt()).isEqualTo(now);
		assertThat(store.release("request", answered.owner(), now.plusSeconds(2))).isTrue();

		var nextPoll = new SimulatedVcPlatformClient(Clock.fixed(now.plusSeconds(2), ZoneOffset.UTC), store);
		assertThat(nextPoll.fetchResult("request").claims()).isEqualTo(new VerifiedClaims("unsw", "z1234567"));
		assertThat(nextPoll.fetchResult("request").reasonCode()).isEqualTo("REQUEST_NOT_FOUND");
	}

	@Test
	void walletCannotAnswerAtTheProcessingLeaseDeadline() {
		createSimulated();
		var poll = store.claim("request", now, Duration.ofSeconds(30));

		assertThatThrownBy(() -> store.answer("request", SimulatedOutcome.VALID, "z1234567", now.plusSeconds(30)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(store.complete("request", poll.owner(), now.plusSeconds(30))).isFalse();
		assertThat(store.claim("request", now.plusSeconds(30), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.UNCERTAIN);
	}

	@Test
	void walletCannotAnswerAtRequestExpiryDuringAPoll() {
		createSimulated();
		store.claim("request", now.plusSeconds(119), Duration.ofSeconds(30));

		assertThatThrownBy(() -> store.answer("request", SimulatedOutcome.VALID, "z1234567", now.plusSeconds(120)))
				.isInstanceOf(IllegalStateException.class);
		assertThat(store.claim("request", now.plusSeconds(120), Duration.ofSeconds(30)).state())
				.isEqualTo(VcRequestStore.State.EXPIRED);
	}

	private void createSimulated() {
		store.create("request", new VcRequestStore.Request(PresentationProfile.STUDENT_SIGN_IN,
				now, now.plusSeconds(120), true, null, null, null, null));
	}
}
