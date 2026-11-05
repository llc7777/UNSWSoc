package com.unswsoc.backend.renewal;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

public record RenewalResponse(UUID renewalId, UUID societyId, String societyName, String memberName, String status,
        Instant requestedAt, Instant previousExpiry, Instant newExpiry, String reasonCode, URI walletUri,
        Instant offerExpiresAt, boolean simulated, String rejectionReason) {
    public static RenewalResponse from(MembershipRenewal renewal, boolean owner) {
        var society = renewal.getMembership().getSociety();
        String status = switch (renewal.getStatus()) {
            case DISPATCHING, UNCERTAIN -> "UNAVAILABLE";
            default -> renewal.getStatus().name();
        };
        return new RenewalResponse(renewal.getId(), society.getId(), society.getName(),
                renewal.getMembership().getUser().getDisplayName(), status, renewal.getRequestedAt(),
                renewal.getSourceExpiresAt(), renewal.getValidUntil(), renewal.getReasonCode(),
                owner && renewal.getStatus() == RenewalStatus.OFFERED ? renewal.ownedWalletUri() : null,
                owner ? renewal.getOfferExpiresAt() : null, renewal.isSimulated(), owner ? renewal.getRejectionReason() : null);
    }

    public RenewalResponse unavailable(String reason) {
        return new RenewalResponse(renewalId, societyId, societyName, memberName, "UNAVAILABLE", requestedAt,
                previousExpiry, newExpiry, reason, null, offerExpiresAt, simulated, rejectionReason);
    }

    @Override
    public String toString() {
        return "RenewalResponse[status=" + status + ", simulated=" + simulated + "]";
    }
}
