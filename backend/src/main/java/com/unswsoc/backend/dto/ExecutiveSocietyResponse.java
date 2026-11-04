package com.unswsoc.backend.dto;

import java.util.UUID;

import com.unswsoc.backend.entity.SocietyStatus;

/** A society the signed-in user is an executive of, for the My Society page; a suspended one carries its reason. */
public record ExecutiveSocietyResponse(UUID societyId, String name, long pendingApplications, SocietyStatus status,
		String suspensionReason) {

	public ExecutiveSocietyResponse(UUID societyId, String name, long pendingApplications) {
		this(societyId, name, pendingApplications, SocietyStatus.APPROVED, null);
	}
}
