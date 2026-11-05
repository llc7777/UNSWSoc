package com.unswsoc.backend.renewal;

import java.time.Instant;
import java.util.UUID;

public record RenewalEligibility(UUID membershipId, UUID societyId, String societyName, boolean eligible,
        String reasonCode, Instant windowOpensAt, Instant currentExpiry, Instant proposedExpiry,
        boolean approvalRequired, boolean simulated, RenewalResponse renewal) { }
