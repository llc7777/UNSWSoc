package com.unswsoc.backend.dto;

import java.util.UUID;

import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;

// Public card data for the society directory, holds no member data.
public record SocietySummaryResponse(
		UUID id,
		String slug,
		String name,
		String description,
		SocietyCategory category) {

	public static SocietySummaryResponse from(Society society) {
		return new SocietySummaryResponse(
				society.getId(),
				society.getSlug(),
				society.getName(),
				society.getDescription(),
				society.getCategory());
	}
}