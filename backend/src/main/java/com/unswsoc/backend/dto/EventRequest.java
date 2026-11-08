package com.unswsoc.backend.dto;

import java.time.Duration;
import java.time.Instant;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.unswsoc.backend.entity.EventEligibility;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/** Body of POST /societies/{societyId}/events, and of PUT /societies/{societyId}/events/{eventId} (H18CBANANA-21). */
public record EventRequest(
		@NotBlank @Size(max = 150) String title,
		@NotBlank @Size(max = 200) String location,
		@NotNull @Schema(description = "Future event start as an ISO 8601 instant with an offset") Instant startsAt,
		@NotNull @Schema(description = "At least one microsecond after startsAt") Instant endsAt,
		@NotNull @Min(1) @Max(10_000) Integer capacity,
		@NotNull EventEligibility eligibility) {

	// PostgreSQL stores timestamps at microsecond precision.
	@AssertTrue(message = "The event must last at least one microsecond")
	@JsonIgnore
	@Schema(hidden = true)
	public boolean isValidTimeWindow() {
		return startsAt == null || endsAt == null
				|| Duration.between(startsAt, endsAt).compareTo(Duration.ofNanos(1_000)) >= 0;
	}
}
