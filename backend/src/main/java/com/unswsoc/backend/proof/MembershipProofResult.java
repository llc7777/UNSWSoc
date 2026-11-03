package com.unswsoc.backend.proof;

import java.time.Instant;

/** A decision for this check only. It is never a reusable authorization token. */
public record MembershipProofResult(String requestId, Status status, String reasonCode,
        boolean simulated, Instant verifiedAt) {
    public enum Status { PENDING, VERIFIED, REFUSED, EXPIRED, UNAVAILABLE }
}
