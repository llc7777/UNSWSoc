package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;

// The signed-in student's own membership in one society, with its status as of now (H18CBANANA-52).
public record MyMembershipResponse(
		UUID societyId,
		String societyName,
		MembershipStatus status,
		Instant joinedAt,
		Instant expiresAt,
		Instant revokedAt) {

	public static MyMembershipResponse from(Membership membership, Instant now) {
		return new MyMembershipResponse(
				membership.getSociety().getId(),
				membership.getSociety().getName(),
				membership.statusAt(now),
				membership.getJoinedAt(),
				membership.getExpiresAt(),
				membership.getRevokedAt());
	}
}
