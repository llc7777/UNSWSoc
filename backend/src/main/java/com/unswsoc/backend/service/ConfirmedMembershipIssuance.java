package com.unswsoc.backend.service;

import java.time.Instant;

/** A trusted provider receipt for one exact membership reference and term. */
public record ConfirmedMembershipIssuance(String issuanceId, Instant activatedAt) {
	@Override
	public String toString() {
		return "ConfirmedMembershipIssuance[redacted]";
	}
}
