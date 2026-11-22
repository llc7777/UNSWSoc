package com.unswsoc.backend.vc;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.Map;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import com.fasterxml.jackson.annotation.JsonProperty;

/** CredWorks ordinary offers have no documented idempotency guarantee. Never retry a POST here. */
public class CredWorksMembershipCredentialIssuer implements MembershipCredentialIssuer {
	public static final String ISSUANCE_ID_PATTERN = "[A-Za-z0-9_-]{22}";
	private final RestClient http;
	private final URI issuerOrigin;
	private final Clock clock;

	public CredWorksMembershipCredentialIssuer(RestClient http, URI issuerOrigin, Clock clock) {
		if (!"https".equals(issuerOrigin.getScheme()) || issuerOrigin.getHost() == null
				|| issuerOrigin.getRawUserInfo() != null || issuerOrigin.getRawQuery() != null
				|| issuerOrigin.getRawFragment() != null
				|| !(issuerOrigin.getPath().isEmpty() || issuerOrigin.getPath().equals("/"))) {
			throw new IllegalArgumentException("Membership issuer must have a pinned HTTPS origin");
		}
		this.http = http;
		this.issuerOrigin = issuerOrigin;
		this.clock = clock;
	}

	@Override
	public MembershipCredentialOffer startIssuance(MembershipIssuanceRequest request) {
		try {
			Offer body = http.post().uri("/management/issuer/offers").body(Map.of(
					"configuration_id", request.configurationId(),
					"claims", Map.of("membership_id", request.membershipId().toString(),
							"society_id", request.societyId().toString(), "member", true),
					"valid_from", request.validFrom().getEpochSecond(),
					"valid_until", request.validUntil().getEpochSecond(),
					"offer_expires_at", request.offerExpiresAt().getEpochSecond(),
					"recipient_jwk_thumbprint", request.recipientJwkThumbprint()))
					.retrieve().body(Offer.class);
			if (body == null || body.uri() == null || body.code() == null || body.expiresAt() == null) {
				throw new IllegalArgumentException();
			}
			URI uri = URI.create(body.uri());
			String path = uri.getRawPath();
			Instant expiry = Instant.ofEpochSecond(body.expiresAt());
			if (!issuerOrigin.getScheme().equals(uri.getScheme()) || !issuerOrigin.getHost().equals(uri.getHost())
					|| issuerOrigin.getPort() != uri.getPort() || uri.getRawUserInfo() != null
					|| uri.getRawFragment() != null || path == null
					|| !path.matches("/oid4vci/offers/" + ISSUANCE_ID_PATTERN)
					|| !body.code().matches("[A-Za-z0-9_-]{43}")
					|| !("code=" + body.code()).equals(uri.getRawQuery())
					|| !expiry.isAfter(clock.instant()) || expiry.isAfter(request.offerExpiresAt())) {
				throw new IllegalArgumentException();
			}
			URI wallet = URI.create("openid-credential-offer://?credential_offer_uri="
					+ URLEncoder.encode(uri.toString(), StandardCharsets.UTF_8));
			return new MembershipCredentialOffer(path.substring(path.lastIndexOf('/') + 1), wallet, expiry, false);
		} catch (RestClientException | IllegalArgumentException e) {
			// Do not retain provider exceptions: their messages can contain capabilities or claims.
			throw new VcPlatformException("Membership offer outcome could not be confirmed");
		}
	}

	@Override
	public MembershipIssuanceResult fetchIssuanceStatus(String issuanceId) {
		if (issuanceId == null || !issuanceId.matches(ISSUANCE_ID_PATTERN)) {
			throw new VcPlatformException("Invalid membership issuance reference");
		}
		try {
			Status body = http.get().uri("/management/issuer/issuances/{id}/status", issuanceId)
					.retrieve().body(Status.class);
			if (body == null || !issuanceId.equals(body.id()) || body.credentialId() == null) {
				throw new IllegalArgumentException();
			}
			if ("revoked".equals(body.state())) {
				return new MembershipIssuanceResult(MembershipIssuanceStatus.FAILED, null, "CREDENTIAL_REVOKED", false);
			}
			if (!"active".equals(body.state())) {
				throw new IllegalArgumentException();
			}
			return new MembershipIssuanceResult(MembershipIssuanceStatus.ISSUED, URI.create(body.credentialId()), null, false);
		} catch (RestClientResponseException e) {
			Error body;
			try {
				body = e.getResponseBodyAs(Error.class);
			} catch (RuntimeException invalid) {
				throw new VcPlatformException("Membership status unavailable");
			}
			if (e.getStatusCode().value() == 409 && body != null && body.error() != null
					&& "ISSUER_ISSUANCE_NOT_ISSUED".equals(body.error().code())) {
				return new MembershipIssuanceResult(MembershipIssuanceStatus.PENDING, null, null, false);
			}
			throw new VcPlatformException("Membership status unavailable");
		} catch (RestClientException | IllegalArgumentException e) {
			throw new VcPlatformException("Membership status unavailable");
		}
	}

	private record Offer(@JsonProperty("credential_offer_uri") String uri,
			@JsonProperty("expires_at") Long expiresAt, @JsonProperty("pre_authorized_code") String code) {}
	private record Status(@JsonProperty("issuance_id") String id,
			@JsonProperty("credential_id") String credentialId, String state) {}
	private record Error(ErrorCode error) {}
	private record ErrorCode(String code) {}
}
