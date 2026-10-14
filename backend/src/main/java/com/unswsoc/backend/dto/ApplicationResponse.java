package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.MembershipApplication;

// An application as its applicant sees it; holds no reviewer or other member data.
public record ApplicationResponse(
		UUID id,
		UUID societyId,
		String societyName,
		ApplicationStatus status,
		Instant appliedAt) {

	public static ApplicationResponse from(MembershipApplication application) {
		return new ApplicationResponse(
				application.getId(),
				application.getSociety().getId(),
				application.getSociety().getName(),
				application.getStatus(),
				application.getAppliedAt());
	}
}