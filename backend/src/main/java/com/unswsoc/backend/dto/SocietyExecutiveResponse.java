package com.unswsoc.backend.dto;

import java.util.UUID;

import com.unswsoc.backend.entity.RoleAssignment;

/** An executive as their society's executives see them: no email, zID or user ID. */
public record SocietyExecutiveResponse(UUID assignmentId, String displayName, String title) {

	public static SocietyExecutiveResponse from(RoleAssignment assignment) {
		String title = assignment.getTitle() != null ? assignment.getTitle() : "Executive";
		return new SocietyExecutiveResponse(assignment.getId(), assignment.getUser().getDisplayName(), title);
	}
}
