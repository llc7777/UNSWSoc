package com.unswsoc.backend.repository;

import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.UserStatus;
import java.time.Instant;
import java.util.UUID;

/** Current database values, without reusing entities cached before the provider call. */
public record MembershipProofSnapshot(UUID societyId, MembershipStatus membershipStatus, Instant joinedAt,
        Instant expiresAt, UserStatus holderStatus, SocietyStatus societyStatus, UserStatus requesterStatus,
        UUID executiveAssignment) {
    @Override
    public String toString() {
        return "MembershipProofSnapshot[redacted]";
    }
}
