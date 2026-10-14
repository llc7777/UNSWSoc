package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.MembershipApplication;

/** What an executive sees per pending application: display name and date only, no student details. */
public record PendingApplicationResponse(UUID applicationId, String displayName, Instant appliedAt) {

	public static PendingApplicationResponse from(MembershipApplication application) {
		return new PendingApplicationResponse(
				application.getId(), application.getApplicant().getDisplayName(), application.getAppliedAt());
	}
}
