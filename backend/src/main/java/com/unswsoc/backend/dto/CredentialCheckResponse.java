package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.CredentialCheck;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;

/** A log entry as the portal shows it: outcome and reason only, no claim values. */
public record CredentialCheckResponse(
		UUID id,
		Instant checkedAt,
		CredentialCheckAction action,
		CredentialCheckResult result,
		String reason,
		UUID userId,
		UUID societyId,
		UUID eventId) {

	public static CredentialCheckResponse from(CredentialCheck check) {
		return new CredentialCheckResponse(check.getId(), check.getCheckedAt(), check.getAction(), check.getResult(),
				check.getReason(), check.getUserId(), check.getSocietyId(), check.getEventId());
	}
}
