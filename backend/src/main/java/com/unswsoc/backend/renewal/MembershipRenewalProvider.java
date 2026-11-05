package com.unswsoc.backend.renewal;

import java.net.URI;
import java.time.Instant;
import java.util.UUID;

/** Trusted native renewal ceremony. A completed receipt includes confirmed wallet storage and predecessor retirement. */
public interface MembershipRenewalProvider {
    boolean simulated();

    boolean available();

    String configurationFingerprint();

    Handoff create(Dispatch dispatch);

    Receipt poll(Dispatch dispatch, String providerRenewalId);

    default void complete(String providerRenewalId, boolean successful) {
        throw new UnsupportedOperationException("Renewal simulation is disabled");
    }

    record Dispatch(UUID operationId, String idempotencyKey, String predecessorIssuanceId, UUID credentialMembershipId,
            UUID societyId, Instant validFrom, Instant validUntil, Instant offerExpiresAt, String configurationFingerprint) {
        @Override
        public String toString() {
            return "MembershipRenewalDispatch[redacted]";
        }
    }

    record Handoff(String providerRenewalId, URI walletUri, Instant expiresAt, boolean simulated) {
        @Override
        public String toString() {
            return "MembershipRenewalHandoff[redacted]";
        }
    }

    enum Status { PENDING, COMPLETED, FAILED, EXPIRED }

    record Receipt(Status status, String successorIssuanceId, boolean predecessorRetired, boolean simulated,
            String reasonCode) { }

    class UnavailableException extends RuntimeException {
        private final boolean uncertain;

        public UnavailableException(String safeReasonCode, boolean uncertain) {
            super(safeReasonCode);
            this.uncertain = uncertain;
        }

        public boolean uncertain() {
            return uncertain;
        }
    }
}
