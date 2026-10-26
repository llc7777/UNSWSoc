package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.params.provider.NullAndEmptySource;
import org.junit.jupiter.params.provider.ValueSource;

class MembershipIssuanceContractTest {

	private static final Instant NOW = Instant.parse("2026-10-22T00:00:00Z");
	private static final URI CREDENTIAL = URI.create("urn:uuid:" + UUID.randomUUID());

	private MembershipIssuanceRequest request(String configuration, String holder, Instant end, Instant expiry) {
		return new MembershipIssuanceRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				configuration, holder, NOW, end, expiry);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", " definition", "definition "})
	void exactConfigurationIsRequired(String configuration) {
		assertThatThrownBy(() -> request(configuration, "h".repeat(43), NOW.plusSeconds(3600), NOW.plusSeconds(600)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@NullAndEmptySource
	@ValueSource(strings = {" ", "not-a-thumbprint", "*******************************************"})
	void holderThumbprintIsRequired(String holder) {
		assertThatThrownBy(() -> request("membership", holder, NOW.plusSeconds(3600), NOW.plusSeconds(600)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void deadlinesCannotOutliveTheMembershipOrStartAtItsEnd() {
		assertThatThrownBy(() -> request("membership", "h".repeat(43), NOW.plusSeconds(300), NOW.plusSeconds(600)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> request("membership", "h".repeat(43), NOW, NOW.plusSeconds(600)))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> request("membership", "h".repeat(43), NOW.plusSeconds(3600), NOW))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void fractionalDatesAreNotSilentlyChangedFromTheRuntimeContract() {
		assertThatThrownBy(() -> request("membership", "h".repeat(43), NOW.plusSeconds(3600), NOW.plusMillis(500)))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@EnumSource(MembershipIssuanceStatus.class)
	void onlyIssuedResultsCanHaveCredentialReferences(MembershipIssuanceStatus status) {
		boolean issued = status == MembershipIssuanceStatus.ISSUED;
		String reason = status == MembershipIssuanceStatus.FAILED || status == MembershipIssuanceStatus.EXPIRED ? "FAILURE" : null;
		var result = new MembershipIssuanceResult(status, issued ? CREDENTIAL : null, reason, true);
		assertThat(result.status()).isEqualTo(status);
		assertThatThrownBy(() -> new MembershipIssuanceResult(status, issued ? null : CREDENTIAL, reason, true))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@ParameterizedTest
	@EnumSource(value = MembershipIssuanceStatus.class, names = {"FAILED", "EXPIRED"})
	void failedAndExpiredResultsRequireReasons(MembershipIssuanceStatus status) {
		assertThatThrownBy(() -> new MembershipIssuanceResult(status, null, null, true))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void pendingAndIssuedResultsCannotCarryFailureReasons() {
		assertThatThrownBy(() -> new MembershipIssuanceResult(MembershipIssuanceStatus.PENDING, null, "FAILURE", true))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new MembershipIssuanceResult(MembershipIssuanceStatus.ISSUED, CREDENTIAL, "FAILURE", true))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void walletAndCredentialReferencesMustBeAbsolute() {
		assertThatThrownBy(() -> new MembershipCredentialOffer("id", URI.create("relative"), NOW, true))
				.isInstanceOf(IllegalArgumentException.class);
		assertThatThrownBy(() -> new MembershipIssuanceResult(MembershipIssuanceStatus.ISSUED, URI.create("relative"), null, true))
				.isInstanceOf(IllegalArgumentException.class);
	}

	@Test
	void sensitiveInputsAndHandoffsAreRedacted() {
		var request = request("membership", "h".repeat(43), NOW.plusSeconds(3600), NOW.plusSeconds(600));
		var offer = new MembershipCredentialOffer("issuance-id", URI.create("https://wallet.test/secret-capability"), NOW, true);
		var result = new MembershipIssuanceResult(MembershipIssuanceStatus.ISSUED, CREDENTIAL, null, true);
		assertThat(request.toString()).doesNotContain(request.membershipId().toString(), request.recipientJwkThumbprint());
		assertThat(offer.toString()).doesNotContain(offer.walletUri().toString(), offer.issuanceId());
		assertThat(result.toString()).doesNotContain(CREDENTIAL.toString());
	}

	@Test
	void realIssuanceCannotSilentlyUseTheSimulator() {
		MembershipCredentialIssuer real = new UnavailableMembershipCredentialIssuer();
		var request = request("membership", "h".repeat(43), NOW.plusSeconds(3600), NOW.plusSeconds(600));
		assertThatThrownBy(() -> real.startIssuance(request)).isInstanceOf(VcPlatformException.class);
		assertThatThrownBy(() -> real.fetchIssuanceStatus("any-id")).isInstanceOf(VcPlatformException.class);
	}
}
