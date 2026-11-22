package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.never;
import static org.mockito.ArgumentMatchers.any;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withServerError;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;

import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

class CredWorksMembershipProofClientTest {
    static final Instant NOW = Instant.parse("2026-11-02T00:00:00Z");
    static final String REQUEST = UUID.randomUUID().toString();
    static final UUID MEMBER = UUID.randomUUID();
    static final UUID SOCIETY = UUID.randomUUID();
    static final MembershipProofProperties CONFIG = new MembershipProofProperties("credworks", "https://verifier.test",
            "private-token", "society-membership", "membership_proof", "urn:test:membership", "1",
            "SocietyMembershipCredential", "did:web:issuer.test", "did:web:verifier.test", "i".repeat(43), "v".repeat(43));

    @Test
    void unavailableAdmissionDoesNotAllocateAProviderSession() {
        var redis = mock(org.springframework.data.redis.core.StringRedisTemplate.class);
        var clock = java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC);
        var admission = new MembershipSessionAdmission(redis, CONFIG, clock, "unswsoc:test:unavailable", 80);
        var builder = RestClient.builder().baseUrl("http://verifier.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new CredWorksMembershipProofClient(CONFIG, builder.build(), clock, admission);

        assertThatThrownBy(() -> client.start(REQUEST, NOW))
                .isInstanceOfSatisfying(org.springframework.web.server.ResponseStatusException.class, failure -> {
                    assertThat(failure.getStatusCode().value()).isEqualTo(503);
                    assertThat(failure.getHeaders().getFirst("Retry-After")).isEqualTo("2");
                });
        server.verify();
    }

    @Test
    void capacityDoesNotRetryCreationOrReplaceTheAdmissionRefusal() {
        var admission = mock(MembershipSessionAdmission.class);
        when(admission.reserve()).thenReturn("ticket");
        var failure = new org.springframework.web.server.ResponseStatusException(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS);
        when(admission.providerCapacity("ticket")).thenReturn(failure);
        var builder = RestClient.builder().baseUrl("http://verifier.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("http://verifier.test/management/sessions"))
                .andRespond(withStatus(org.springframework.http.HttpStatus.TOO_MANY_REQUESTS)
                        .body("{\"error\":{\"code\":\"SESSION_CAPACITY\"}}")
                        .contentType(MediaType.APPLICATION_JSON));
        var client = new CredWorksMembershipProofClient(CONFIG, builder.build(),
                java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC), admission);
        assertThatThrownBy(() -> client.start(REQUEST, NOW)).isSameAs(failure);
        verify(admission).reserve();
        verify(admission, never()).confirmed(any(), any());
        server.verify();
    }

    @Test
    void providerRestartAndRetentionLossRequireANewCeremonyWithoutInventingARefusal() {
        for (var status : new org.springframework.http.HttpStatus[] {
                org.springframework.http.HttpStatus.NOT_FOUND, org.springframework.http.HttpStatus.GONE}) {
            var builder = RestClient.builder().baseUrl("http://verifier.test");
            var server = MockRestServiceServer.bindTo(builder).build();
            server.expect(requestTo("http://verifier.test/management/sessions/" + "s".repeat(43) + "/result"))
                    .andRespond(withStatus(status).body("{\"error\":{\"code\":\"SESSION_EXPIRED\"}}")
                            .contentType(MediaType.APPLICATION_JSON));
            var client = new CredWorksMembershipProofClient(CONFIG, builder.build(),
                    java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
            var result = client.result(REQUEST, claim());
            assertThat(result.status()).isEqualTo(MembershipProofResult.Status.EXPIRED);
            assertThat(result.reason()).isEqualTo("PROVIDER_SESSION_LOST");
            server.verify();
        }
    }

    @Test
    void genericCreateAndSameCapabilityResultRetryKeepTheirOwnScope() {
        var builder = RestClient.builder().baseUrl("http://verifier.test");
        var server = MockRestServiceServer.bindTo(builder).build();
        var client = new CredWorksMembershipProofClient(CONFIG, builder.build(), java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
        server.expect(requestTo("http://verifier.test/management/sessions"))
                .andExpect(jsonPath("$.configuration_id").value("society-membership"))
                .andExpect(jsonPath("$.profile").value("membership_proof"))
                .andExpect(jsonPath("$.interaction_id").value(REQUEST))
                .andRespond(withSuccess(new ObjectMapper().writeValueAsString(Map.of(
                        "session_id", "s".repeat(43), "correlation_capability", "c".repeat(43),
                        "interaction_id", REQUEST, "activation_uri", "openid4vp://authorize?request_uri=x",
                        "request_uri", "https://verifier.test/request/x", "expires_at", NOW.plusSeconds(120).getEpochSecond())),
                        MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://verifier.test/management/sessions/" + "s".repeat(43) + "/result"))
                .andExpect(header("X-Session-Capability", "c".repeat(43))).andRespond(withServerError());
        server.expect(requestTo("http://verifier.test/management/sessions/" + "s".repeat(43) + "/result"))
                .andExpect(header("X-Session-Capability", "c".repeat(43)))
                .andRespond(withStatus(org.springframework.http.HttpStatus.REQUEST_TIMEOUT)
                        .body("{\"error\":{\"code\":\"REQUEST_DEADLINE\"}}")
                        .contentType(MediaType.APPLICATION_JSON));
        server.expect(requestTo("http://verifier.test/management/sessions/" + "s".repeat(43) + "/result"))
                .andExpect(header("X-Session-Capability", "c".repeat(43)))
                .andRespond(withSuccess(new ObjectMapper().writeValueAsString(body()), MediaType.APPLICATION_JSON));
        assertThat(client.start(REQUEST, NOW.minusSeconds(1)).expiresAt()).isEqualTo(NOW.plusSeconds(120));
        assertThat(client.result(REQUEST, claim()).status()).isEqualTo(MembershipProofResult.Status.UNAVAILABLE);
        assertThat(client.result(REQUEST, claim()).status()).isEqualTo(MembershipProofResult.Status.UNAVAILABLE);
        assertThat(client.result(REQUEST, claim()).status()).isEqualTo(MembershipProofResult.Status.VERIFIED);
        server.verify();
        var delayedBuilder = RestClient.builder().baseUrl("http://verifier.test");
        var delayedServer = MockRestServiceServer.bindTo(delayedBuilder).build();
        delayedServer.expect(requestTo("http://verifier.test/management/sessions/" + "s".repeat(43) + "/result"))
                .andRespond(withSuccess(new ObjectMapper().writeValueAsString(body()), MediaType.APPLICATION_JSON));
        var lateClient = new CredWorksMembershipProofClient(CONFIG, delayedBuilder.build(),
                java.time.Clock.fixed(NOW.plusSeconds(60), java.time.ZoneOffset.UTC));
        assertThat(lateClient.result(REQUEST, claim()).reason()).isEqualTo("EVIDENCE_STALE");
        delayedServer.verify();
        for (var status : new org.springframework.http.HttpStatus[] {
                org.springframework.http.HttpStatus.OK, org.springframework.http.HttpStatus.INTERNAL_SERVER_ERROR}) {
            var boundedBuilder = RestClient.builder().baseUrl("http://verifier.test");
            var boundedServer = MockRestServiceServer.bindTo(boundedBuilder).build();
            boundedServer.expect(requestTo("http://verifier.test/management/sessions/" + "s".repeat(43) + "/result"))
                    .andRespond(org.springframework.test.web.client.response.MockRestResponseCreators.withStatus(status)
                            .body("x".repeat(65_537)).contentType(MediaType.APPLICATION_JSON));
            var boundedClient = new CredWorksMembershipProofClient(CONFIG, boundedBuilder.build(),
                    java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
            assertThat(boundedClient.result(REQUEST, claim()).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
            boundedServer.verify();
        }
    }

    @Test
    void evidencePinsExactPathsTypedClaimsAndFreshnessFailClosed() {
        var client = new CredWorksMembershipProofClient(CONFIG, RestClient.create(), java.time.Clock.fixed(NOW, java.time.ZoneOffset.UTC));
        assertThat(client.validate(REQUEST, claim(), NOW, body()).status()).isEqualTo(MembershipProofResult.Status.VERIFIED);
        for (String code : new String[] {"FRESHNESS_CHECK_FAILED", "STATUS_CHECK_FAILED", "arbitrary-untrusted-text"}) {
            var refusal = Map.of("status", "refused", "interaction_id", REQUEST, "error", Map.of("code", code));
            assertThat(client.validate(REQUEST, claim(), NOW, refusal).reason())
                    .isEqualTo(code.equals("arbitrary-untrusted-text") ? "PROVIDER_REFUSED" : code);
        }
        for (String pin : new String[] {"issuer_did", "verifier_did", "definition_id", "definition_version",
                "credential_type", "profile", "issuer_public_jwk_sha256_thumbprint",
                "verifier_public_jwk_sha256_thumbprint", "holder_public_jwk_sha256_thumbprint"}) {
            var invalid = body();
            evidence(invalid).put(pin, "wrong");
            assertThat(client.validate(REQUEST, claim(), NOW, invalid).status()).as(pin)
                    .isEqualTo(MembershipProofResult.Status.REFUSED);
        }
        for (Object invalidMember : new Object[] {"true", 1, false}) {
            var invalid = body();
            claims(invalid).put("member", invalidMember);
            assertThat(client.validate(REQUEST, claim(), NOW, invalid).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        }
        var invalid = body();
        evidence(invalid).put("claim_paths", java.util.List.of(java.util.List.of("credentialSubject", "member")));
        assertThat(client.validate(REQUEST, claim(), NOW, invalid).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        invalid = body();
        evidence(invalid).put("verified_at", Long.toString(NOW.getEpochSecond()));
        assertThat(client.validate(REQUEST, claim(), NOW, invalid).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        invalid = body();
        evidence(invalid).put("expires_at", NOW.getEpochSecond());
        assertThat(client.validate(REQUEST, claim(), NOW, invalid).reason()).isEqualTo("EVIDENCE_STALE");
        invalid = body();
        claims(invalid).put("student_id", "z1234567");
        assertThat(client.validate(REQUEST, claim(), NOW, invalid).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
    }

    static RedisMembershipProofStore.Claim claim() {
        return new RedisMembershipProofStore.Claim("CLAIMED", "fence", NOW.minusSeconds(1), NOW.plusSeconds(120),
                "s".repeat(43), "c".repeat(43), "", "");
    }

    static Map<String, Object> body() {
        var evidence = new HashMap<String, Object>();
        evidence.put("issuer_did", CONFIG.issuerDid());
        evidence.put("verifier_did", CONFIG.verifierDid());
        evidence.put("issuer_public_jwk_sha256_thumbprint", CONFIG.issuerKeyThumbprint());
        evidence.put("verifier_public_jwk_sha256_thumbprint", CONFIG.verifierKeyThumbprint());
        evidence.put("holder_public_jwk_sha256_thumbprint", "h".repeat(43));
        evidence.put("definition_id", CONFIG.definitionId());
        evidence.put("definition_version", CONFIG.definitionVersion());
        evidence.put("credential_type", CONFIG.credentialType());
        evidence.put("profile", CONFIG.profile());
        evidence.put("claim_paths", MembershipProofRequest.CLAIMS.stream().map(name -> java.util.List.of("credentialSubject", name)).toList());
        evidence.put("verified_at", NOW.getEpochSecond());
        evidence.put("expires_at", NOW.plusSeconds(60).getEpochSecond());
        return new HashMap<>(Map.of("status", "verified", "interaction_id", REQUEST, "evidence", evidence,
                "claims", new HashMap<>(Map.of("membership_id", MEMBER.toString(), "society_id", SOCIETY.toString(), "member", true))));
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> evidence(Map<String, Object> body) {
        return (Map<String, Object>) body.get("evidence");
    }

    @SuppressWarnings("unchecked")
    static Map<String, Object> claims(Map<String, Object> body) {
        return (Map<String, Object>) body.get("claims");
    }
}
