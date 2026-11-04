package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateVoteRequest(
		@NotBlank @Size(max = 150) String title,
		@Size(max = 2000) String description,
		@NotNull Instant opensAt,
		@NotNull Instant closesAt,
		@NotNull Instant eligibilityCutoff,
		@NotNull @Size(min = 2, max = 10) List<@NotBlank @Size(max = 150) String> options) {}
