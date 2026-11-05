package com.unswsoc.backend.renewal;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.ObjectMapper;

/** Native receipt-confirmed renewal, pinned to the reviewed CredWorks runtime revision. */
public final class CredWorksMembershipRenewalProvider implements MembershipRenewalProvider {
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final int MAX_RESPONSE_BYTES = 65_536;
    private static final Set<String> CREATED_FIELDS = Set.of("version", "renewal_id", "status", "renewal_request_uri", "expires_at");
    private static final Set<String> STATUS_FIELDS = Set.of("issuance_id", "credential_id", "state", "revoked_at",
            "status_list_credential", "status_list_index");
    private final MembershipRenewalProperties properties;
    private final RestClient http;
    private final Clock clock;

    public CredWorksMembershipRenewalProvider(MembershipRenewalProperties properties, Clock clock) {
        this(properties, client(properties), clock);
    }

    CredWorksMembershipRenewalProvider(MembershipRenewalProperties properties, RestClient http) {
        this(properties, http, Clock.systemUTC());
    }

    CredWorksMembershipRenewalProvider(MembershipRenewalProperties properties, RestClient http, Clock clock) {
        this.properties = properties;
        this.http = http;
        this.clock = clock;
    }

    private static RestClient client(MembershipRenewalProperties properties) {
        var factory = new JdkClientHttpRequestFactory(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(4))
                .followRedirects(HttpClient.Redirect.NEVER).build());
        factory.setReadTimeout(Duration.ofSeconds(4));
        return RestClient.builder().baseUrl(properties.configured()
                ? MembershipRenewalProperties.normalizedOrigin(properties.managementUrl()) : "")
                .defaultHeader(HttpHeaders.AUTHORIZATION, "Bearer " + (properties.managementToken() == null ? "" : properties.managementToken()))
                .requestFactory(factory).build();
    }

    @Override
    public boolean simulated() {
        return false;
    }

    @Override
    public boolean available() {
        return properties.configured();
    }

    @Override
    public String configurationFingerprint() {
        return properties.fingerprint();
    }

    @Override
    public Handoff create(Dispatch dispatch) {
        Created created = replay(dispatch);
        return new Handoff(created.id(), created.uri(), created.expires(), false);
    }

    @Override
    public Receipt poll(Dispatch dispatch, String providerRenewalId) {
        if (!RenewalProviderSupport.opaque(providerRenewalId, 22)) {
            throw new UnavailableException("PROVIDER_RESULT_INVALID", false);
        }
        Created created = replay(dispatch);
        if (!providerRenewalId.equals(created.id())) {
            throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
        }
        return switch (created.status()) {
            // Native creation replay reads the stored phase without expiring an unused lease.
            // awaiting_holder guarantees there is no successor. An issued unconfirmed successor
            // (awaiting_receipt) must remain pending even after the original offer deadline.
            case "awaiting_holder" -> clock.instant().isBefore(created.expires())
                    ? new Receipt(Status.PENDING, null, false, false, null)
                    : new Receipt(Status.EXPIRED, null, false, false, "OFFER_EXPIRED");
            case "awaiting_receipt", "retiring" -> new Receipt(Status.PENDING, null, false, false, null);
            case "cancelled" -> new Receipt(Status.FAILED, null, false, false, "PROVIDER_CANCELLED");
            case "expired" -> new Receipt(Status.EXPIRED, null, false, false, "OFFER_EXPIRED");
            case "completed" -> completed(dispatch, providerRenewalId);
            default -> throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
        };
    }

    private Receipt completed(Dispatch dispatch, String renewalId) {
        // The management create response omits the successor ID. This exact derivation is pinned to
        // 239edc2278835685da1c7bbae64a2cbd50885ed6/apps/partner-runtime/src/issuer.ts:737-739.
        String successor = RenewalProviderSupport.sha256Url(JSON.writeValueAsString(
                java.util.List.of("credworks-renewal-successor-v1", renewalId))).substring(0, 22);
        if (successor.equals(dispatch.predecessorIssuanceId())) {
            throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
        }
        String predecessorState = issuanceState(dispatch.predecessorIssuanceId());
        String successorState = issuanceState(successor);
        if (!"revoked".equals(predecessorState)) {
            throw new UnavailableException("PREDECESSOR_NOT_RETIRED", true);
        }
        if (!"active".equals(successorState)) {
            return new Receipt(Status.FAILED, null, true, false, "SUCCESSOR_REVOKED");
        }
        return new Receipt(Status.COMPLETED, successor, true, false, null);
    }

    private String issuanceState(String issuanceId) {
        ProviderResponse response = exchange(http.get().uri("/management/issuer/issuances/{id}/status", issuanceId));
        if (response.status() != 200) {
            throw new UnavailableException("PROVIDER_STATE_UNAVAILABLE", true);
        }
        Map<?, ?> body = response.body();
        String origin = MembershipRenewalProperties.normalizedOrigin(properties.issuerOrigin());
        if (body == null || !body.keySet().equals(STATUS_FIELDS) || !issuanceId.equals(body.get("issuance_id"))
                || !(origin + "/credentials/" + issuanceId).equals(body.get("credential_id"))
                || !(body.get("state") instanceof String state) || !Set.of("active", "revoked").contains(state)
                || !(origin + "/oid4vci/status/revocation.jwt").equals(body.get("status_list_credential"))
                || !(body.get("status_list_index") instanceof String index) || !index.matches("[0-9]{1,20}")
                || body.get("revoked_at") != null && (!integer(body.get("revoked_at"))
                || ((Number) body.get("revoked_at")).longValue() < 0)
                || "active".equals(body.get("state")) && body.get("revoked_at") != null) {
            throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
        }
        return (String) body.get("state");
    }

    private Created replay(Dispatch dispatch) {
        if (!available()) {
            throw new UnavailableException("RENEWAL_NOT_CONFIGURED", false);
        }
        RenewalProviderSupport.validate(dispatch, configurationFingerprint());
        ProviderResponse response = exchange(http.post().uri("/management/issuer/renewals")
                .header("Idempotency-Key", dispatch.idempotencyKey()).contentType(MediaType.APPLICATION_JSON)
                .body(RenewalProviderSupport.body(properties, dispatch)));
        if (response.status() != 201) {
            boolean uncertain = response.status() >= 500 || response.status() == 408 || response.status() == 429
                    || response.status() >= 200 && response.status() < 400;
            throw new UnavailableException("RENEWAL_PROVIDER_UNAVAILABLE", uncertain);
        }
        try {
            Map<?, ?> body = response.body();
            if (body == null || !body.keySet().equals(CREATED_FIELDS) || !integer(body.get("version"))
                    || ((Number) body.get("version")).longValue() != 1 || !RenewalProviderSupport.opaque(body.get("renewal_id"), 22)
                    || !(body.get("status") instanceof String status)
                    || !Set.of("awaiting_holder", "awaiting_receipt", "retiring", "completed", "cancelled", "expired").contains(status)
                    || !integer(body.get("expires_at")) || !(body.get("renewal_request_uri") instanceof String uri)) {
                throw new IllegalArgumentException();
            }
            String id = (String) body.get("renewal_id");
            Instant expires = Instant.ofEpochSecond(((Number) body.get("expires_at")).longValue());
            URI wallet = URI.create(uri);
            String expected = MembershipRenewalProperties.normalizedOrigin(properties.issuerOrigin()) + "/partner-renewals/" + id;
            if (!expires.equals(dispatch.offerExpiresAt()) || wallet.getRawFragment() != null || wallet.getRawUserInfo() != null
                    || wallet.getRawQuery() == null || !wallet.getRawQuery().matches("capability=[A-Za-z0-9_-]{43}")
                    || !uri.equals(expected + "?" + wallet.getRawQuery())) {
                throw new IllegalArgumentException();
            }
            return new Created(id, status, wallet, expires);
        } catch (RuntimeException invalid) {
            throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
        }
    }

    private static ProviderResponse exchange(RestClient.RequestHeadersSpec<?> request) {
        try {
            return request.exchange((ignored, response) -> {
                byte[] bytes = response.getBody().readNBytes(MAX_RESPONSE_BYTES + 1);
                if (bytes.length > MAX_RESPONSE_BYTES) {
                    throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
                }
                MediaType type = response.getHeaders().getContentType();
                if (response.getStatusCode().is2xxSuccessful() && (type == null || !MediaType.APPLICATION_JSON.isCompatibleWith(type))) {
                    throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
                }
                Map<?, ?> body = null;
                if (bytes.length > 0) {
                    try {
                        body = JSON.readValue(bytes, Map.class);
                    } catch (RuntimeException malformed) {
                        if (response.getStatusCode().is2xxSuccessful()) {
                            throw new UnavailableException("PROVIDER_RESULT_INVALID", true);
                        }
                    }
                }
                return new ProviderResponse(response.getStatusCode().value(), body);
            });
        } catch (UnavailableException sanitized) {
            throw sanitized;
        } catch (RuntimeException unavailable) {
            // Never attach request URLs, bearer/idempotency headers, capabilities or untrusted response text.
            throw new UnavailableException("RENEWAL_PROVIDER_UNAVAILABLE", true);
        }
    }

    private static boolean integer(Object value) {
        return value instanceof Integer || value instanceof Long;
    }

    private record ProviderResponse(int status, Map<?, ?> body) { }
    private record Created(String id, String status, URI uri, Instant expires) { }
}
