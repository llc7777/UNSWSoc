package com.unswsoc.backend.proof;

import java.math.BigDecimal;
import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpHeaders;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.databind.ObjectMapper;

/** Validates generic membership evidence without entering the Education identity namespace. */
@Component
public class CredWorksMembershipProofClient {
    private static final int MAX_BODY_BYTES = 65_536;
    private static final ObjectMapper JSON = new ObjectMapper();
    private final MembershipProofProperties config;
    private final RestClient http;
    private final Clock clock;
    private final MembershipSessionAdmission admission;

    @Autowired
    public CredWorksMembershipProofClient(MembershipProofProperties config, Clock clock, MembershipSessionAdmission admission) {
        this.clock = clock;
        this.config = config;
        this.admission = admission;
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(4)).build());
        factory.setReadTimeout(Duration.ofSeconds(4));
        this.http = RestClient.builder().baseUrl(config.managementUrl() == null ? "" : config.managementUrl())
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + config.managementToken())
                .requestFactory(factory).build();
    }

    CredWorksMembershipProofClient(MembershipProofProperties config, RestClient http, Clock clock) {
        this(config, http, clock, null);
    }

    CredWorksMembershipProofClient(MembershipProofProperties config, RestClient http, Clock clock,
            MembershipSessionAdmission admission) {
        this.clock = clock;
        this.config = config;
        this.http = http;
        this.admission = admission;
    }

    public Created start(String requestId, Instant now) {
        return start(requestId, now, "Confirm current membership of this society");
    }

    public Created start(String requestId, Instant now, String purpose) {
        String ticket = admission == null ? null : admission.reserve();
        ProviderResponse response = exchange(http.post().uri("/management/sessions").body(Map.of(
                "configuration_id", config.configurationId(), "profile", config.profile(),
                "interaction_id", requestId, "purpose", purpose)));
        if (response.status() == 429 && "SESSION_CAPACITY".equals(errorCode(response.body())) && admission != null) {
            throw admission.providerCapacity(ticket);
        }
        if (response.status() < 200 || response.status() >= 300) {
            throw new IllegalArgumentException("Membership verifier could not create a session");
        }
        Map<?, ?> body = response.body();
        Instant receivedAt = clock.instant();
        if (body == null || !requestId.equals(body.get("interaction_id"))
                || !capability(body.get("session_id")) || !capability(body.get("correlation_capability"))
                || !(body.get("activation_uri") instanceof String activation)
                || !(body.get("request_uri") instanceof String requestUri)
                || !integer(body.get("expires_at"))) {
            throw new IllegalArgumentException("Invalid membership verifier session");
        }
        Instant expires = Instant.ofEpochSecond(((Number) body.get("expires_at")).longValue());
        URI uri = URI.create(activation);
        URI request = URI.create(requestUri);
        if (!"openid4vp".equals(uri.getScheme()) || !request.isAbsolute()
                || !receivedAt.isBefore(expires) || expires.isAfter(receivedAt.plusSeconds(120))) {
            throw new IllegalArgumentException("Invalid membership verifier session");
        }
        if (admission != null) {
            admission.confirmed(ticket, expires);
        }
        return new Created((String) body.get("session_id"), (String) body.get("correlation_capability"), uri, expires);
    }

    public Decision result(String request, RedisMembershipProofStore.Claim session) {
        try {
            ProviderResponse response = exchange(http.post().uri("/management/sessions/{id}/result", session.remote())
                    .header("X-Session-Capability", session.capability()).body(Map.of()));
            if (response.status() == 409 && "RESULT_PENDING".equals(errorCode(response.body()))) {
                return new Decision(MembershipProofResult.Status.PENDING, null, null, null);
            }
            if (response.status() >= 500 || response.status() == 429 || response.status() == 408) {
                return unavailable();
            }
            if (response.status() == 404 || response.status() == 410) {
                return new Decision(MembershipProofResult.Status.EXPIRED, "PROVIDER_SESSION_LOST", null, null);
            }
            if (response.status() != 200) {
                return refused("PROVIDER_REFUSED");
            }
            return validate(request, session, clock.instant(), response.body());
        } catch (RestClientException failure) {
            // Current CredWorks retains ordinary results. Retry with the same session and capability.
            return unavailable();
        } catch (IllegalArgumentException failure) {
            return refused("RESULT_INVALID");
        }
    }

    Decision validate(String request, RedisMembershipProofStore.Claim session, Instant now, Map<?, ?> body) {
        if (body == null || !request.equals(body.get("interaction_id"))) {
            return refused("RESULT_INVALID");
        }
        if ("refused".equals(body.get("status"))) {
            String code = errorCode(body);
            return refused(Set.of("FRESHNESS_CHECK_FAILED", "STATUS_CHECK_FAILED").contains(code)
                    ? code : "PROVIDER_REFUSED");
        }
        if (!"verified".equals(body.get("status")) || !(body.get("claims") instanceof Map<?, ?> claims)
                || !(body.get("evidence") instanceof Map<?, ?> evidence)
                || !claims.keySet().equals(Set.copyOf(MembershipProofRequest.CLAIMS))
                || !(claims.get("membership_id") instanceof String membership)
                || !(claims.get("society_id") instanceof String society)
                || !(claims.get("member") instanceof Boolean)) {
            return refused("RESULT_INVALID");
        }
        List<List<String>> paths = MembershipProofRequest.CLAIMS.stream()
                .map(name -> List.of("credentialSubject", name)).toList();
        if (!config.issuerDid().equals(evidence.get("issuer_did"))
                || !config.verifierDid().equals(evidence.get("verifier_did"))
                || !config.issuerKeyThumbprint().equals(evidence.get("issuer_public_jwk_sha256_thumbprint"))
                || !config.verifierKeyThumbprint().equals(evidence.get("verifier_public_jwk_sha256_thumbprint"))
                || !(evidence.get("holder_public_jwk_sha256_thumbprint") instanceof String holder)
                || !MembershipProofProperties.thumbprint(holder)
                || !config.credentialType().equals(evidence.get("credential_type"))
                || !config.definitionId().equals(evidence.get("definition_id"))
                || !config.definitionVersion().equals(evidence.get("definition_version"))
                || !config.profile().equals(evidence.get("profile"))
                || !(evidence.get("claim_paths") instanceof List<?> disclosed)
                || disclosed.size() != paths.size() || !disclosed.containsAll(paths)
                || !integer(evidence.get("verified_at")) || !(evidence.get("expires_at") instanceof Number expiry)) {
            return refused("RESULT_INVALID");
        }
        long verified = ((Number) evidence.get("verified_at")).longValue();
        BigDecimal deadline;
        try {
            deadline = new BigDecimal(expiry.toString());
        } catch (NumberFormatException malformed) {
            return refused("RESULT_INVALID");
        }
        BigDecimal current = BigDecimal.valueOf(now.getEpochSecond()).add(BigDecimal.valueOf(now.getNano(), 9));
        if (verified < session.startedAt().getEpochSecond() || verified > now.getEpochSecond()
                || verified >= session.expiresAt().getEpochSecond() || deadline.compareTo(current) <= 0
                || deadline.compareTo(BigDecimal.valueOf(verified)) <= 0) {
            return refused("EVIDENCE_STALE");
        }
        if (!Boolean.TRUE.equals(claims.get("member"))) {
            return refused("MEMBERSHIP_REQUIRED");
        }
        try {
            UUID membershipId = UUID.fromString(membership);
            UUID societyId = UUID.fromString(society);
            if (!membershipId.toString().equals(membership) || !societyId.toString().equals(society)) {
                return refused("RESULT_INVALID");
            }
            return new Decision(MembershipProofResult.Status.VERIFIED, null, membershipId, societyId, deadline);
        } catch (IllegalArgumentException malformed) {
            return refused("RESULT_INVALID");
        }
    }

    private static ProviderResponse exchange(RestClient.RequestHeadersSpec<?> request) {
        return request.exchange((ignored, response) -> {
            byte[] bytes = response.getBody().readNBytes(MAX_BODY_BYTES + 1);
            if (bytes.length > MAX_BODY_BYTES) {
                throw new IllegalArgumentException("Membership verifier response exceeds limit");
            }
            int status = response.getStatusCode().value();
            Map<?, ?> body = null;
            if (bytes.length > 0) {
                try {
                    body = JSON.readValue(bytes, Map.class);
                } catch (RuntimeException malformed) {
                    if (status >= 200 && status < 300) {
                        throw new IllegalArgumentException("Invalid membership verifier response");
                    }
                }
            }
            return new ProviderResponse(status, body);
        });
    }

    private static String errorCode(Map<?, ?> body) {
        if (body != null && body.get("error") instanceof Map<?, ?> error && error.get("code") instanceof String code) {
            return code;
        }
        return "";
    }

    private record ProviderResponse(int status, Map<?, ?> body) { }

    private static boolean integer(Object value) {
        return value instanceof Integer || value instanceof Long;
    }

    private static boolean capability(Object value) {
        return value instanceof String string && string.matches("[A-Za-z0-9_-]{43}");
    }

    static Decision refused(String reason) {
        return new Decision(MembershipProofResult.Status.REFUSED, reason, null, null);
    }

    static Decision unavailable() {
        return new Decision(MembershipProofResult.Status.UNAVAILABLE, "PROVIDER_UNAVAILABLE", null, null);
    }

    public record Created(String sessionId, String capability, URI uri, Instant expiresAt) {
        @Override
        public String toString() {
            return "MembershipProofCreated[expiresAt=" + expiresAt + "]";
        }
    }

    public record Decision(MembershipProofResult.Status status, String reason, UUID membership, UUID society,
            BigDecimal deadline) {
        public Decision(MembershipProofResult.Status status, String reason, UUID membership, UUID society) {
            this(status, reason, membership, society, null);
        }
    }
}
