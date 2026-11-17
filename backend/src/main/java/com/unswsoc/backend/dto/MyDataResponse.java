package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;

import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.UserStatus;

/**
 * Everything the portal stores about the signed-in student: their account row, their roles, and how many
 * records of each kind point at them. Records are counted straight from the database, so the list stays
 * accurate as features add rows.
 */
public record MyDataResponse(Account account, List<Role> roles, List<Records> records) {

	/** email is null when the account only has the internal placeholder address from sign-in. */
	public record Account(String displayName, String studentIdentifier, String email, UserStatus status,
			Instant createdAt) {}

	/** societyName is null for a global role. */
	public record Role(RoleName role, String societyName, String title) {}

	public record Records(Kind kind, long count) {}

	public enum Kind {
		MEMBERSHIPS,
		MEMBERSHIP_APPLICATIONS,
		MEMBERSHIP_RENEWALS,
		SOCIETY_REQUESTS,
		EVENT_REGISTRATIONS,
		EVENT_ATTENDANCE,
		VOTE_PARTICIPATIONS,
		CREDENTIAL_RESULTS,
		CREDENTIAL_CHECK_LOG
	}
}
