package com.unswsoc.backend.vc;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

class CredWorksMembershipCredentialIssuerTest {
	static final Instant NOW = Instant.parse("2026-10-30T00:00:00Z");
	static final String ID = "a".repeat(22);
	static final String CODE = "b".repeat(43);
	MockRestServiceServer server;
	CredWorksMembershipCredentialIssuer issuer;
	MembershipIssuanceRequest request;

	@BeforeEach
	void setup() {
		var builder = RestClient.builder().baseUrl("http://runtime.test");
		server = MockRestServiceServer.bindTo(builder).build();
		issuer = new CredWorksMembershipCredentialIssuer(builder.build(), URI.create("https://issuer.test"),
				Clock.fixed(NOW, ZoneOffset.UTC));
		request = new MembershipIssuanceRequest(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
				"membership_v1", "h".repeat(43), NOW.minusSeconds(10), NOW.plusSeconds(3600), NOW.plusSeconds(600));
	}

	@Test
	void exactOfferContractUsesOnlyServerMembershipAndWalletBinding() {
		server.expect(requestTo("http://runtime.test/management/issuer/offers"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(jsonPath("$.configuration_id").value("membership_v1"))
				.andExpect(jsonPath("$.recipient_jwk_thumbprint").value("h".repeat(43)))
				.andExpect(jsonPath("$.claims.membership_id").value(request.membershipId().toString()))
				.andExpect(jsonPath("$.claims.society_id").value(request.societyId().toString()))
				.andExpect(jsonPath("$.claims.member").value(true))
				.andExpect(jsonPath("$.claims.student_id").doesNotExist())
				.andExpect(jsonPath("$.valid_until").value(request.validUntil().getEpochSecond()))
				.andRespond(withStatus(HttpStatus.CREATED).contentType(MediaType.APPLICATION_JSON)
						.body(offer("https://issuer.test")));
		var result = issuer.startIssuance(request);
		assertThat(result.issuanceId()).isEqualTo(ID);
		assertThat(result.walletUri().toString()).startsWith("openid-credential-offer://?credential_offer_uri=https%3A%2F%2Fissuer.test");
		assertThat(result.simulated()).isFalse();
		assertThat(result.toString()).doesNotContain(CODE);
		server.verify();
	}

	@Test
	void foreignOfferOriginIsUncertainAndDoesNotLeakCapabilities() {
		server.expect(requestTo("http://runtime.test/management/issuer/offers"))
				.andRespond(withSuccess(offer("https://attacker.test"), MediaType.APPLICATION_JSON));
		assertThatThrownBy(() -> issuer.startIssuance(request)).isInstanceOf(VcPlatformException.class)
				.hasMessage("Membership offer outcome could not be confirmed").hasNoCause();
		server.verify();
	}

	@Test
	void pendingIsNotIssuedAndExactCommittedStatusIsRepeatable() {
		String endpoint = "http://runtime.test/management/issuer/issuances/" + ID + "/status";
		server.expect(requestTo(endpoint)).andRespond(withStatus(HttpStatus.CONFLICT)
				.contentType(MediaType.APPLICATION_JSON).body("{\"error\":{\"code\":\"ISSUER_ISSUANCE_NOT_ISSUED\"}}"));
		server.expect(requestTo(endpoint)).andRespond(withSuccess("{\"issuance_id\":\"" + ID
				+ "\",\"credential_id\":\"https://issuer.test/credentials/" + ID + "\",\"state\":\"active\"}", MediaType.APPLICATION_JSON));
		assertThat(issuer.fetchIssuanceStatus(ID).status()).isEqualTo(MembershipIssuanceStatus.PENDING);
		assertThat(issuer.fetchIssuanceStatus(ID).status()).isEqualTo(MembershipIssuanceStatus.ISSUED);
		server.verify();
	}

	@Test
	void unexpectedConflictDoesNotBecomePendingAndReferenceCannotAlterPath() {
		server.expect(requestTo("http://runtime.test/management/issuer/issuances/" + ID + "/status"))
				.andRespond(withStatus(HttpStatus.CONFLICT).contentType(MediaType.APPLICATION_JSON)
						.body("{\"error\":{\"code\":\"ISSUER_STATE_UNAVAILABLE\"}}"));
		assertThatThrownBy(() -> issuer.fetchIssuanceStatus(ID)).isInstanceOf(VcPlatformException.class);
		assertThatThrownBy(() -> issuer.fetchIssuanceStatus("../another")).isInstanceOf(VcPlatformException.class);
		server.verify();
	}

	private String offer(String origin) {
		return "{\"credential_offer_uri\":\"" + origin + "/oid4vci/offers/" + ID + "?code=" + CODE
				+ "\",\"expires_at\":" + request.offerExpiresAt().getEpochSecond() + ",\"pre_authorized_code\":\"" + CODE + "\"}";
	}
}
