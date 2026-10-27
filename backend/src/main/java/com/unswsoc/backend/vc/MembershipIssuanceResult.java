package com.unswsoc.backend.vc;

import java.net.URI;
import java.util.Objects;

/** Outcome metadata only. Credential bytes, bearer codes and holder keys never appear here. */
public record MembershipIssuanceResult(
		MembershipIssuanceStatus status, URI credentialId, String reasonCode, boolean simulated) {

	public MembershipIssuanceResult {
		Objects.requireNonNull(status, "status");
		if ((status == MembershipIssuanceStatus.ISSUED) != (credentialId != null)) {
			throw new IllegalArgumentException("A credential reference is required exactly when issuance succeeds");
		}
		if (credentialId != null && !credentialId.isAbsolute()) {
			throw new IllegalArgumentException("Credential references must be absolute URIs");
		}
		boolean failure = status == MembershipIssuanceStatus.FAILED || status == MembershipIssuanceStatus.EXPIRED;
		if (failure ? reasonCode == null || reasonCode.isBlank() : reasonCode != null) {
			throw new IllegalArgumentException("A reason code is required exactly for failed or expired issuance");
		}
	}

	@Override
	public String toString() {
		return "MembershipIssuanceResult[status=" + status + ", simulated=" + simulated + "]";
	}
}
