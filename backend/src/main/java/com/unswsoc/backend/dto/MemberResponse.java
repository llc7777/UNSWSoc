package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;

/** A member as the society's executives see them: display name, when they joined and their membership. */
public record MemberResponse(
		UUID membershipId, String displayName, Instant joinedAt, Instant expiresAt, MembershipStatus status) {

	public static MemberResponse from(Membership membership) {
		return new MemberResponse(membership.getId(), membership.getUser().getDisplayName(),
				membership.getJoinedAt(), membership.getExpiresAt(), membership.getStatus());
	}
}
