package com.unswsoc.backend.membership;

import java.time.Instant;

public record MembershipResponse(Long membershipId, Long userId, MembershipRole role, Instant expiresAt) {

	static MembershipResponse from(Membership membership) {
		return new MembershipResponse(
				membership.getId(), membership.getUserId(), membership.getRole(), membership.getExpiresAt());
	}
}
