package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.NoSuchElementException;
import java.util.UUID;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SimulatedMembershipCredentialIssuerTest {

	private static final Instant NOW = Instant.parse("2026-10-22T00:00:00Z");
	private static final UUID MEMBERSHIP = UUID.randomUUID();
	private static final UUID SOCIETY = UUID.randomUUID();
	private final MutableClock clock = new MutableClock(NOW);
	private final SimulatedMembershipCredentialIssuer client = new SimulatedMembershipCredentialIssuer(clock);

	private MembershipIssuanceRequest request() {
		return new MembershipIssuanceRequest(UUID.randomUUID(), MEMBERSHIP, SOCIETY, "test-membership-definition",
				"h".repeat(43), NOW, NOW.plusSeconds(3600), NOW.plusSeconds(600));
	}

	@Test
	void offerIsSimulatedAndNotAnIssuedCredential() {
		var request = request();
		var offer = client.startIssuance(request);

		assertThat(offer.simulated()).isTrue();
		assertThat(offer.walletUri().getScheme()).isEqualTo("unswsoc-simulated-issuance");
		assertThat(offer.expiresAt()).isEqualTo(request.offerExpiresAt());
		var result = client.fetchIssuanceStatus(offer.issuanceId());
		assertThat(result.status()).isEqualTo(MembershipIssuanceStatus.PENDING);
		assertThat(result.simulated()).isTrue();
		assertThat(result.credentialId()).isNull();
	}

	@Test
	void explicitWalletCompletionIssuesOneCredentialWithRepeatableStatus() {
		var request = request();
		var offer = client.startIssuance(request);
		client.completeIssuance(offer.issuanceId(), true);
		var result = client.fetchIssuanceStatus(offer.issuanceId());

		assertThat(result.status()).isEqualTo(MembershipIssuanceStatus.ISSUED);
		assertThat(result.credentialId().getScheme()).isEqualTo("urn");
		assertThat(result.simulated()).isTrue();
		assertThat(client.fetchIssuanceStatus(offer.issuanceId())).isEqualTo(result);
		client.completeIssuance(offer.issuanceId(), true);
		assertThat(client.fetchIssuanceStatus(offer.issuanceId())).isEqualTo(result);
		assertThat(client.startIssuance(request)).isEqualTo(offer);
	}

	@Test
	void terminalFailureHasNoCredentialAndRetryKeepsItsOriginalOperation() {
		var request = request();
		var offer = client.startIssuance(request);
		client.completeIssuance(offer.issuanceId(), false);

		var result = client.fetchIssuanceStatus(offer.issuanceId());
		assertThat(result.status()).isEqualTo(MembershipIssuanceStatus.FAILED);
		assertThat(result.reasonCode()).isEqualTo("SIMULATED_ISSUANCE_FAILED");
		assertThat(result.credentialId()).isNull();
		assertThat(client.startIssuance(request)).isEqualTo(offer);
		assertThatThrownBy(() -> client.completeIssuance(offer.issuanceId(), true))
				.isInstanceOf(IllegalStateException.class);
	}

	@Test
	void outageBeforeAllocationDoesNotConsumeAnOperation() {
		var request = request();
		var smallClient = new SimulatedMembershipCredentialIssuer(clock, 1);
		smallClient.setAvailable(false);
		assertThatThrownBy(() -> smallClient.startIssuance(request)).isInstanceOf(VcPlatformException.class);
		smallClient.setAvailable(true);
		var offer = smallClient.startIssuance(request);
		assertThat(smallClient.fetchIssuanceStatus(offer.issuanceId()).status()).isEqualTo(MembershipIssuanceStatus.PENDING);
	}

	@Test
	void outageDuringPollingNeverInventsSuccessAndRecoveryPreservesTheOffer() {
		var request = request();
		var offer = client.startIssuance(request);
		client.setAvailable(false);
		assertThatThrownBy(() -> client.fetchIssuanceStatus(offer.issuanceId())).isInstanceOf(VcPlatformException.class);
		assertThatThrownBy(() -> client.startIssuance(request)).isInstanceOf(VcPlatformException.class);
		assertThatThrownBy(() -> client.completeIssuance(offer.issuanceId(), true)).isInstanceOf(VcPlatformException.class);
		client.setAvailable(true);
		assertThat(client.startIssuance(request)).isEqualTo(offer);
		assertThat(client.fetchIssuanceStatus(offer.issuanceId()).status()).isEqualTo(MembershipIssuanceStatus.PENDING);
	}

	@Test
	void concurrentDuplicateStartsReturnTheSameOffer() throws Exception {
		var request = request();
		var smallClient = new SimulatedMembershipCredentialIssuer(clock, 1);
		try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
			var results = new ArrayList<Future<MembershipCredentialOffer>>();
			for (int i = 0; i < 16; i++) {
				results.add(pool.submit(() -> smallClient.startIssuance(request)));
			}
			var expected = results.getFirst().get();
			for (var result : results) {
				assertThat(result.get()).isEqualTo(expected);
			}
		}
	}

	@ParameterizedTest
	@ValueSource(strings = {"membership", "society", "configuration", "holder", "validFrom", "validUntil", "offerExpiry"})
	void operationCannotBeReboundToDifferentInput(String changed) {
		var original = request();
		var offer = client.startIssuance(original);
		var conflicting = new MembershipIssuanceRequest(original.operationId(),
				changed.equals("membership") ? UUID.randomUUID() : original.membershipId(),
				changed.equals("society") ? UUID.randomUUID() : original.societyId(),
				changed.equals("configuration") ? "other-definition" : original.configurationId(),
				changed.equals("holder") ? "x".repeat(43) : original.recipientJwkThumbprint(),
				changed.equals("validFrom") ? NOW.minusSeconds(1) : original.validFrom(),
				changed.equals("validUntil") ? NOW.plusSeconds(7200) : original.validUntil(),
				changed.equals("offerExpiry") ? NOW.plusSeconds(300) : original.offerExpiresAt());

		assertThatThrownBy(() -> client.startIssuance(conflicting)).isInstanceOf(IllegalArgumentException.class);
		assertThat(client.startIssuance(original)).isEqualTo(offer);
	}

	@Test
	void pendingOfferExpiresAtTheExactDeadlineAndCannotBeCompleted() {
		var request = request();
		var offer = client.startIssuance(request);
		clock.advance(Duration.ofSeconds(600));

		var result = client.fetchIssuanceStatus(offer.issuanceId());
		assertThat(result.status()).isEqualTo(MembershipIssuanceStatus.EXPIRED);
		assertThat(result.reasonCode()).isEqualTo("OFFER_EXPIRED");
		assertThat(client.startIssuance(request)).isEqualTo(offer);
		assertThatThrownBy(() -> client.completeIssuance(offer.issuanceId(), true)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void completionAlsoChecksExpiryWithoutAnEarlierPoll() {
		var offer = client.startIssuance(request());
		clock.advance(Duration.ofSeconds(600));
		assertThatThrownBy(() -> client.completeIssuance(offer.issuanceId(), true)).isInstanceOf(IllegalStateException.class);
		assertThat(client.fetchIssuanceStatus(offer.issuanceId()).status()).isEqualTo(MembershipIssuanceStatus.EXPIRED);
	}

	@Test
	void issuedResultRemainsIssuanceHistoryAfterOfferExpiry() {
		var offer = client.startIssuance(request());
		clock.advance(Duration.ofSeconds(599));
		client.completeIssuance(offer.issuanceId(), true);
		var issued = client.fetchIssuanceStatus(offer.issuanceId());
		clock.advance(Duration.ofSeconds(4000));
		assertThat(client.fetchIssuanceStatus(offer.issuanceId())).isEqualTo(issued);
		assertThatThrownBy(() -> client.completeIssuance(offer.issuanceId(), false)).isInstanceOf(IllegalStateException.class);
	}

	@Test
	void invalidFirstStartDoesNotAllocateCapacity() {
		var request = request();
		var smallClient = new SimulatedMembershipCredentialIssuer(clock, 1);
		clock.advance(Duration.ofSeconds(600));
		assertThatThrownBy(() -> smallClient.startIssuance(request)).isInstanceOf(IllegalArgumentException.class);
		var replacement = new MembershipIssuanceRequest(request.operationId(), MEMBERSHIP, SOCIETY,
				request.configurationId(), request.recipientJwkThumbprint(), NOW,
				request.validUntil(), NOW.plusSeconds(900));
		assertThat(smallClient.startIssuance(replacement)).isNotNull();
	}

	@Test
	void futureValidityAndOverlongOfferAreRefused() {
		var request = request();
		var future = new MembershipIssuanceRequest(request.operationId(), MEMBERSHIP, SOCIETY,
				request.configurationId(), request.recipientJwkThumbprint(), NOW.plusSeconds(1),
				request.validUntil(), request.offerExpiresAt());
		var overlong = new MembershipIssuanceRequest(UUID.randomUUID(), MEMBERSHIP, SOCIETY,
				request.configurationId(), request.recipientJwkThumbprint(), NOW,
				request.validUntil(), NOW.plusSeconds(601));
		assertThatThrownBy(() -> client.startIssuance(future)).isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> client.startIssuance(overlong)).isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void capacityIsBoundedWithoutLosingRetryHistory() {
		var smallClient = new SimulatedMembershipCredentialIssuer(clock, 1);
		var original = request();
		var offer = smallClient.startIssuance(original);
		assertThatThrownBy(() -> smallClient.startIssuance(request())).isInstanceOf(VcPlatformException.class);
		assertThat(smallClient.startIssuance(original)).isEqualTo(offer);
	}

	@Test
	void unknownIssuanceNeverReportsSuccess() {
		var result = client.fetchIssuanceStatus("unknown");
		assertThat(result.status()).isEqualTo(MembershipIssuanceStatus.FAILED);
		assertThat(result.reasonCode()).isEqualTo("ISSUANCE_NOT_FOUND");
		assertThat(result.credentialId()).isNull();
		assertThatThrownBy(() -> client.completeIssuance("unknown", true)).isInstanceOf(NoSuchElementException.class);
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
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

		@Override
		public Instant instant() {
			return now;
		}
	}
}
