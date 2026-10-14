package com.unswsoc.backend.dto;

import com.unswsoc.backend.entity.RoleAssignment;

// Only the public title and display name; never email or other user details.
public record ExecutiveResponse(String title, String displayName) {

	public static ExecutiveResponse from(RoleAssignment assignment) {
		String title = assignment.getTitle() != null ? assignment.getTitle() : "Executive";
		return new ExecutiveResponse(title, assignment.getUser().getDisplayName());
	}
}