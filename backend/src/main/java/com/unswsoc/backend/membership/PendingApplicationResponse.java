package com.unswsoc.backend.membership;

import java.time.Instant;

/** What an executive sees per pending application: display name and date only, no student details. */
public record PendingApplicationResponse(Long applicationId, String displayName, Instant appliedAt) {

	static PendingApplicationResponse from(MembershipApplication application) {
		return new PendingApplicationResponse(
				application.getId(), application.getApplicantDisplayName(), application.getAppliedAt());
	}
}
