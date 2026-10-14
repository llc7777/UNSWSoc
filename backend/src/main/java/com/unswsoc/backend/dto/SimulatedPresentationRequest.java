package com.unswsoc.backend.dto;

import com.unswsoc.backend.vc.SimulatedOutcome;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;

/** What the simulated wallet answers with. studentId is needed for a VALID sign-in. */
public record SimulatedPresentationRequest(
		@NotNull SimulatedOutcome outcome,
		@Pattern(regexp = "z\\d{7}", message = "must be a zID like z1234567") String studentId) {}
