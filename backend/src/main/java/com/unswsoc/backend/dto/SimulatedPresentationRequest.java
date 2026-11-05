package com.unswsoc.backend.dto;

import com.unswsoc.backend.vc.SimulatedOutcome;
import jakarta.validation.constraints.NotNull;

/** What the simulated wallet answers with. The request store validates studentId only for a VALID sign-in. */
public record SimulatedPresentationRequest(
		@NotNull SimulatedOutcome outcome,
		String studentId) {}
