package com.unswsoc.backend.renewal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class MembershipRenewalProviderTests {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final Instant NOW = Instant.parse("2026-11-04T04:00:00Z");
    private static final String RENEWAL = "r".repeat(22);
    private static final String PREDECESSOR = "p".repeat(22);
    // Independent vector for the pinned issuer.ts:737-739 successor derivation.
    private static final String SUCCESSOR = "LdMSd02AxOoxG76OU3Gfvn";
    private static final MembershipRenewalProperties CONFIG = properties("credworks", "https://management.test",
            "private-management-token", "https://issuer.test", MembershipRenewalProperties.PINNED_REVISION);

    @Test
    void createAndPollReuseThePrivateKeyExactBodyAndValidateBothCommittedIssuances() {
        Fixture fixture = fixture();
        var dispatch = dispatch();
        expectCreation(fixture, dispatch, created("awaiting_holder"));
        expectCreation(fixture, dispatch, created("completed"));
        expectStatus(fixture, PREDECESSOR, "revoked");
        expectStatus(fixture, SUCCESSOR, "active");

        var handoff = fixture.provider().create(dispatch);
        assertThat(handoff.providerRenewalId()).isEqualTo(RENEWAL);
        assertThat(handoff.walletUri().toString()).isEqualTo("https://issuer.test/partner-renewals/" + RENEWAL
                + "?capability=" + "c".repeat(43));
        assertThat(handoff.expiresAt()).isEqualTo(dispatch.offerExpiresAt());
        assertThat(handoff.simulated()).isFalse();
        var receipt = fixture.provider().poll(dispatch, handoff.providerRenewalId());
        assertThat(receipt.status()).isEqualTo(MembershipRenewalProvider.Status.COMPLETED);
        assertThat(receipt.successorIssuanceId()).isEqualTo(SUCCESSOR).isNotEqualTo(RENEWAL);
        assertThat(receipt.predecessorRetired()).isTrue();
        assertThat(receipt.simulated()).isFalse();
        fixture.server().verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"awaiting_holder", "awaiting_receipt", "retiring"})
    void anOfferOrIssuedSuccessorWithoutCompletedRetirementRemainsPending(String phase) {
        Fixture fixture = fixture();
        expectCreation(fixture, dispatch(), created(phase));
        assertThat(fixture.provider().poll(dispatch(), RENEWAL).status()).isEqualTo(MembershipRenewalProvider.Status.PENDING);
        fixture.server().verify();
    }

    @Test
    void unusedLeaseExpiresButAnIssuedOrCompletedReplacementIsStillRecoveredAfterItsOfferDeadline() {
        Fixture unused = fixture(NOW.plusSeconds(600));
        expectCreation(unused, dispatch(), created("awaiting_holder"));
        assertThat(unused.provider().poll(dispatch(), RENEWAL).status()).isEqualTo(MembershipRenewalProvider.Status.EXPIRED);
        unused.server().verify();

        Fixture issued = fixture(NOW.plusSeconds(601));
        expectCreation(issued, dispatch(), created("awaiting_receipt"));
        assertThat(issued.provider().poll(dispatch(), RENEWAL).status()).isEqualTo(MembershipRenewalProvider.Status.PENDING);
        issued.server().verify();

        Fixture completed = fixture(NOW.plusSeconds(601));
        expectCreation(completed, dispatch(), created("completed"));
        expectStatus(completed, PREDECESSOR, "revoked");
        expectStatus(completed, SUCCESSOR, "active");
        assertThat(completed.provider().poll(dispatch(), RENEWAL).status()).isEqualTo(MembershipRenewalProvider.Status.COMPLETED);
        completed.server().verify();
    }

    @Test
    void completedPhaseCannotActivateAnUnretiredPredecessorOrRevokedSuccessor() {
        Fixture unretired = fixture();
        expectCreation(unretired, dispatch(), created("completed"));
        expectStatus(unretired, PREDECESSOR, "active");
        expectStatus(unretired, SUCCESSOR, "active");
        assertThatThrownBy(() -> unretired.provider().poll(dispatch(), RENEWAL))
                .isInstanceOf(MembershipRenewalProvider.UnavailableException.class).hasMessage("PREDECESSOR_NOT_RETIRED");
        unretired.server().verify();

        Fixture revoked = fixture();
        expectCreation(revoked, dispatch(), created("completed"));
        expectStatus(revoked, PREDECESSOR, "revoked");
        expectStatus(revoked, SUCCESSOR, "revoked");
        var receipt = revoked.provider().poll(dispatch(), RENEWAL);
        assertThat(receipt.status()).isEqualTo(MembershipRenewalProvider.Status.FAILED);
        assertThat(receipt.reasonCode()).isEqualTo("SUCCESSOR_REVOKED");
        revoked.server().verify();
    }

    @ParameterizedTest
    @ValueSource(strings = {"other-origin", "http", "userinfo", "fragment", "duplicate-capability", "wrong-id", "expiry", "unknown-field", "unknown-phase"})
    void malformedOrSubstitutedHandoffsNeverReachTheBrowser(String corruption) {
        Fixture fixture = fixture();
        Map<String, Object> body = created("awaiting_holder");
        String uri = (String) body.get("renewal_request_uri");
        switch (corruption) {
            case "other-origin" -> body.put("renewal_request_uri", uri.replace("issuer.test", "attacker.test"));
            case "http" -> body.put("renewal_request_uri", uri.replace("https:", "http:"));
            case "userinfo" -> body.put("renewal_request_uri", uri.replace("https://", "https://secret@"));
            case "fragment" -> body.put("renewal_request_uri", uri + "#secret");
            case "duplicate-capability" -> body.put("renewal_request_uri", uri + "&capability=" + "x".repeat(43));
            case "wrong-id" -> body.put("renewal_id", "x".repeat(22));
            case "expiry" -> body.put("expires_at", NOW.plusSeconds(601).getEpochSecond());
            case "unknown-field" -> body.put("credential", "private-credential");
            case "unknown-phase" -> body.put("status", "issued");
            default -> throw new IllegalStateException();
        }
        expectCreation(fixture, dispatch(), body);
        assertThatThrownBy(() -> fixture.provider().create(dispatch()))
                .isInstanceOf(MembershipRenewalProvider.UnavailableException.class).hasMessage("PROVIDER_RESULT_INVALID")
                .hasNoCause();
        fixture.server().verify();
    }

    @Test
    void exactStatusIdentityAndOriginAreRequiredEvenAfterACompletedReply() {
        Fixture fixture = fixture();
        expectCreation(fixture, dispatch(), created("completed"));
        Map<String, Object> tampered = status(PREDECESSOR, "revoked");
        tampered.put("credential_id", "https://attacker.test/credentials/" + PREDECESSOR);
        fixture.server().expect(requestTo("https://management.test/management/issuer/issuances/" + PREDECESSOR + "/status"))
                .andRespond(withSuccess(JSON.writeValueAsString(tampered), MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> fixture.provider().poll(dispatch(), RENEWAL))
                .isInstanceOf(MembershipRenewalProvider.UnavailableException.class).hasMessage("PROVIDER_RESULT_INVALID");
        fixture.server().verify();
    }

    @Test
    void lostOrOversizedResponsesAreUncertainAndNeverExposeRemoteTextOrSecrets() {
        for (HttpStatus status : new HttpStatus[] {HttpStatus.SERVICE_UNAVAILABLE, HttpStatus.BAD_REQUEST}) {
            Fixture fixture = fixture();
            fixture.server().expect(requestTo("https://management.test/management/issuer/renewals"))
                    .andRespond(withStatus(status).body("private-management-token private-capability").contentType(MediaType.TEXT_PLAIN));
            assertThatThrownBy(() -> fixture.provider().create(dispatch()))
                    .isInstanceOfSatisfying(MembershipRenewalProvider.UnavailableException.class, failure -> {
                        assertThat(failure.uncertain()).isEqualTo(status.is5xxServerError());
                        assertThat(failure.getMessage()).isEqualTo("RENEWAL_PROVIDER_UNAVAILABLE");
                        assertThat(failure.getCause()).isNull();
                    });
            fixture.server().verify();
        }
        Fixture oversized = fixture();
        oversized.server().expect(requestTo("https://management.test/management/issuer/renewals"))
                .andRespond(withStatus(HttpStatus.CREATED).body("x".repeat(65_537)).contentType(MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> oversized.provider().create(dispatch()))
                .isInstanceOf(MembershipRenewalProvider.UnavailableException.class).hasMessage("PROVIDER_RESULT_INVALID");
        oversized.server().verify();
    }

    @Test
    void disabledOrUnpinnedConfigurationNeverCallsAnIssuerAndSecretsAreRedacted() {
        assertThat(CONFIG.configured()).isTrue();
        assertThat(CONFIG.toString()).doesNotContain("private-management-token", "management.test");
        assertThat(dispatch().toString()).doesNotContain(dispatch().idempotencyKey(), PREDECESSOR);
        assertThat(properties("credworks", "http://remote.test", "token", "https://issuer.test", MembershipRenewalProperties.PINNED_REVISION)
                .configured()).isFalse();
        assertThat(properties("credworks", "http://127.0.0.1:3081", "token", "https://issuer.test", MembershipRenewalProperties.PINNED_REVISION)
                .configured()).isTrue();
        assertThat(properties("credworks", "https://management.test", "token", "http://issuer.test", MembershipRenewalProperties.PINNED_REVISION)
                .configured()).isFalse();
        var unpinned = properties("credworks", "https://management.test", "token", "https://issuer.test", "");
        assertThat(unpinned.configured()).isFalse();
        assertThat(new CredWorksMembershipRenewalProvider(unpinned, Clock.fixed(NOW, ZoneOffset.UTC)).available()).isFalse();
        var disabled = new DisabledMembershipRenewalProvider(properties("disabled", null, null, null, ""));
        assertThat(disabled.available()).isFalse();
        assertThatThrownBy(() -> disabled.create(dispatch())).hasMessage("RENEWAL_NOT_CONFIGURED");
        assertThatThrownBy(() -> disabled.complete(RENEWAL, true)).isInstanceOf(UnsupportedOperationException.class);
    }

    private static Fixture fixture() {
        return fixture(NOW);
    }

    private static Fixture fixture(Instant now) {
        var builder = RestClient.builder().baseUrl("https://management.test")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + CONFIG.managementToken());
        var server = MockRestServiceServer.bindTo(builder).build();
        return new Fixture(new CredWorksMembershipRenewalProvider(CONFIG, builder.build(), Clock.fixed(now, ZoneOffset.UTC)), server);
    }

    private static void expectCreation(Fixture fixture, MembershipRenewalProvider.Dispatch dispatch, Map<String, Object> body) {
        fixture.server().expect(requestTo("https://management.test/management/issuer/renewals"))
                .andExpect(method(HttpMethod.POST)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + CONFIG.managementToken()))
                .andExpect(header("Idempotency-Key", dispatch.idempotencyKey()))
                .andExpect(jsonPath("$.version").value(1))
                .andExpect(jsonPath("$.predecessor_issuance_id").value(PREDECESSOR))
                .andExpect(jsonPath("$.configuration_id").value("society-membership"))
                .andExpect(jsonPath("$.claims.membership_id").value(dispatch.credentialMembershipId().toString()))
                .andExpect(jsonPath("$.claims.society_id").value(dispatch.societyId().toString()))
                .andExpect(jsonPath("$.claims.member").value(true))
                .andExpect(jsonPath("$.recipient_jwk_thumbprint").doesNotExist())
                .andExpect(jsonPath("$.offer_expires_at").value(dispatch.offerExpiresAt().getEpochSecond()))
                .andRespond(withStatus(HttpStatus.CREATED).body(JSON.writeValueAsString(body)).contentType(MediaType.APPLICATION_JSON));
    }

    private static void expectStatus(Fixture fixture, String id, String state) {
        fixture.server().expect(requestTo("https://management.test/management/issuer/issuances/" + id + "/status"))
                .andExpect(method(HttpMethod.GET)).andExpect(header(HttpHeaders.AUTHORIZATION, "Bearer " + CONFIG.managementToken()))
                .andRespond(withSuccess(JSON.writeValueAsString(status(id, state)), MediaType.APPLICATION_JSON));
    }

    private static Map<String, Object> created(String phase) {
        return new HashMap<>(Map.of("version", 1, "renewal_id", RENEWAL, "status", phase,
                "renewal_request_uri", "https://issuer.test/partner-renewals/" + RENEWAL + "?capability=" + "c".repeat(43),
                "expires_at", NOW.plusSeconds(600).getEpochSecond()));
    }

    private static Map<String, Object> status(String id, String state) {
        Map<String, Object> body = new HashMap<>(Map.of("issuance_id", id, "credential_id", "https://issuer.test/credentials/" + id,
                "state", state, "status_list_credential", "https://issuer.test/oid4vci/status/revocation.jwt", "status_list_index", "17"));
        body.put("revoked_at", "revoked".equals(state) ? NOW.getEpochSecond() : null);
        return body;
    }

    private static MembershipRenewalProvider.Dispatch dispatch() {
        return new MembershipRenewalProvider.Dispatch(UUID.fromString("11111111-1111-1111-1111-111111111111"), "i".repeat(43),
                PREDECESSOR, UUID.fromString("22222222-2222-2222-2222-222222222222"),
                UUID.fromString("33333333-3333-3333-3333-333333333333"), NOW, NOW.plusSeconds(31_536_000),
                NOW.plusSeconds(600), CONFIG.fingerprint());
    }

    private static MembershipRenewalProperties properties(String mode, String management, String token, String issuer, String revision) {
        return new MembershipRenewalProperties(mode, management, token, issuer, "society-membership", revision);
    }

    private record Fixture(CredWorksMembershipRenewalProvider provider, MockRestServiceServer server) { }
}
