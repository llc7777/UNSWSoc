package com.unswsoc.backend.dto;

import java.time.Instant;

import com.unswsoc.backend.entity.EventEligibility;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of POST /societies/{societyId}/events, and of PUT /societies/{societyId}/events/{eventId} (H18CBANANA-21). */
public record EventRequest(
		@NotBlank @Size(max = 150) String title,
		@NotBlank @Size(max = 200) String location,
		@NotNull Instant startsAt,
		@NotNull Instant endsAt,
		@NotNull @Min(1) @Max(10_000) Integer capacity,
		@NotNull EventEligibility eligibility) {}
