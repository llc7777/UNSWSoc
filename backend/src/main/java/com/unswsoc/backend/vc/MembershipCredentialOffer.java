package com.unswsoc.backend.vc;

import java.net.URI;
import java.time.Instant;
import java.util.Objects;

/** Portal issuance reference and confidential wallet handoff. An offer is not an issued credential. */
public record MembershipCredentialOffer(String issuanceId, URI walletUri, Instant expiresAt, boolean simulated) {

	public MembershipCredentialOffer {
		Objects.requireNonNull(walletUri, "walletUri");
		Objects.requireNonNull(expiresAt, "expiresAt");
		if (issuanceId == null || issuanceId.isBlank() || !walletUri.isAbsolute()) {
			throw new IllegalArgumentException("An issuance reference and absolute wallet URI are required");
		}
	}

	@Override
	public String toString() {
		return "MembershipCredentialOffer[redacted]";
	}
}
