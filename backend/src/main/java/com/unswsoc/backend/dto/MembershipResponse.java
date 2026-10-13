package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;

public record MembershipResponse(UUID membershipId, UUID userId, MembershipStatus status, Instant expiresAt) {

	public static MembershipResponse from(Membership membership) {
		return new MembershipResponse(
				membership.getId(), membership.getUser().getId(), membership.getStatus(), membership.getExpiresAt());
	}
}
