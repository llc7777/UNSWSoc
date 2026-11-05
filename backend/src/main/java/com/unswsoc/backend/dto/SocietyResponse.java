package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;

public record SocietyResponse(
		UUID id,
		String slug,
		String name,
		String description,
		SocietyStatus status,
		String rejectionReason,
		String suspensionReason,
		Instant createdAt) {

	public static SocietyResponse from(Society society) {
		return new SocietyResponse(
				society.getId(),
				society.getSlug(),
				society.getName(),
				society.getDescription(),
				society.getStatus(),
				society.getRejectionReason(),
				society.getSuspensionReason(),
				society.getCreatedAt());
	}
}
