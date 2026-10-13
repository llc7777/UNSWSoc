package com.unswsoc.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

public record CreateSocietyRequest(
		@NotBlank @Size(max = 100) @Pattern(regexp = "(?s).*[A-Za-z0-9].*") String name,
		@NotBlank @Size(max = 2000) String description) {}
