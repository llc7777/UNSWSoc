package com.unswsoc.backend.vc;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

/**
 * Server-built issuance intent. The adapter maps membership/society IDs to the approved
 * configuration's subject definition; no student ID, display name or email is needed here.
 * configurationId and the recipient key must come from trusted application state, not a form.
 */
public record MembershipIssuanceRequest(
		UUID operationId,
		UUID membershipId,
		UUID societyId,
		String configurationId,
		String recipientJwkThumbprint,
		Instant validFrom,
		Instant validUntil,
		Instant offerExpiresAt) {

	public MembershipIssuanceRequest {
		Objects.requireNonNull(operationId, "operationId");
		Objects.requireNonNull(membershipId, "membershipId");
		Objects.requireNonNull(societyId, "societyId");
		Objects.requireNonNull(validFrom, "validFrom");
		Objects.requireNonNull(validUntil, "validUntil");
		Objects.requireNonNull(offerExpiresAt, "offerExpiresAt");
		if (configurationId == null || configurationId.isBlank() || !configurationId.equals(configurationId.trim())) {
			throw new IllegalArgumentException("An exact credential configuration is required");
		}
		if (recipientJwkThumbprint == null || !recipientJwkThumbprint.matches("[A-Za-z0-9_-]{43}")) {
			throw new IllegalArgumentException("An authorized recipient JWK thumbprint is required");
		}
		if (!validUntil.isAfter(validFrom) || !offerExpiresAt.isAfter(validFrom) || offerExpiresAt.isAfter(validUntil)) {
			throw new IllegalArgumentException("Offer and credential deadlines must fit within the validity interval");
		}
		if (validFrom.getNano() != 0 || validUntil.getNano() != 0 || offerExpiresAt.getNano() != 0) {
			throw new IllegalArgumentException("Issuance times must use Unix-second precision");
		}
	}

	@Override
	public String toString() {
		return "MembershipIssuanceRequest[redacted]";
	}
}
