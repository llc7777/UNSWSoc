package com.unswsoc.backend.dto;

import java.util.UUID;

import com.unswsoc.backend.entity.RoleAssignment;

/** An executive as their society's executives see them: no email, zID or user ID. `you` marks the viewer's own role. */
public record SocietyExecutiveResponse(UUID assignmentId, String displayName, String title, boolean you) {

	public static SocietyExecutiveResponse from(RoleAssignment assignment, UUID viewerId) {
		String title = assignment.getTitle() != null ? assignment.getTitle() : "Executive";
		return new SocietyExecutiveResponse(assignment.getId(), assignment.getUser().getDisplayName(), title,
				assignment.getUser().getId().equals(viewerId));
	}
}
