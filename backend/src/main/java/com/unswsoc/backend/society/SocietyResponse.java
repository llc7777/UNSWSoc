package com.unswsoc.backend.society;

import java.time.Instant;

public record SocietyResponse(
		Long id,
		String name,
		String description,
		String category,
		SocietyStatus status,
		Instant requestedAt,
		Instant decidedAt,
		String rejectionReason) {

	static SocietyResponse from(Society society) {
		return new SocietyResponse(
				society.getId(),
				society.getName(),
				society.getDescription(),
				society.getCategory(),
				society.getStatus(),
				society.getRequestedAt(),
				society.getDecidedAt(),
				society.getRejectionReason());
	}
}
