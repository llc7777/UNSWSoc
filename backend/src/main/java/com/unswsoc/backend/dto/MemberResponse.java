package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;

/**
 * A member as the society's executives see them: display name, when they joined and their membership. A revoked
 * membership also carries when it was revoked and the reason the executive gave, which the member never sees.
 */
public record MemberResponse(
		UUID membershipId, String displayName, Instant joinedAt, Instant expiresAt, MembershipStatus status,
		Instant revokedAt, String revocationReason) {

	public static MemberResponse from(Membership membership) {
		return new MemberResponse(membership.getId(), membership.getUser().getDisplayName(),
				membership.getJoinedAt(), membership.getExpiresAt(), membership.getStatus(),
				membership.getRevokedAt(), membership.getRevocationReason());
	}
}
