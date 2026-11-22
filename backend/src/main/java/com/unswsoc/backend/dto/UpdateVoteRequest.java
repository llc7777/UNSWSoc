package com.unswsoc.backend.dto;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonIgnore;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateVoteRequest(
		@NotBlank @Size(max = 150) String title,
		@Size(max = 2000) String description,
		@NotNull @Schema(description = "Vote opening instant, including its UTC offset") Instant opensAt,
		@NotNull @Schema(description = "A future instant at least one microsecond after opensAt") Instant closesAt,
		@NotNull @Schema(description = "Membership eligibility cutoff, on or before opensAt") Instant eligibilityCutoff,
		@NotNull @Size(min = 2, max = 10) List<@NotBlank @Size(max = 150) String> options) {

	// PostgreSQL stores timestamps at microsecond precision.
	@AssertTrue(message = "The vote must last at least one microsecond")
	@JsonIgnore
	@Schema(hidden = true)
	public boolean isValidTimeWindow() {
		return opensAt == null || closesAt == null
				|| Duration.between(opensAt, closesAt).compareTo(Duration.ofNanos(1_000)) >= 0;
	}
}
