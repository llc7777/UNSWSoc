package com.unswsoc.backend.dto;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;

// Public society page data. executives appear by title and display name only.
public record SocietyDetailResponse(
		UUID id,
		String slug,
		String name,
		String description,
		SocietyCategory category,
		List<ExecutiveResponse> executives,
		List<SocietyLinkResponse> links) {

	public static SocietyDetailResponse from(Society society, List<RoleAssignment> executives) {
		return new SocietyDetailResponse(
				society.getId(),
				society.getSlug(),
				society.getName(),
				society.getDescription(),
				society.getCategory(),
				executives.stream().map(ExecutiveResponse::from).toList(),
				society.getLinks().stream().map(SocietyLinkResponse::from).toList());
	}
}
