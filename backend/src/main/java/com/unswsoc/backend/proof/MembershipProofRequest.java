package com.unswsoc.backend.proof;

import java.net.URI;
import java.time.Instant;
import java.util.List;

public record MembershipProofRequest(String requestId, URI walletUri, List<String> requestedClaims,
        Instant expiresAt, boolean simulated) {
    public static final List<String> CLAIMS = List.of("membership_id", "society_id", "member");
}
