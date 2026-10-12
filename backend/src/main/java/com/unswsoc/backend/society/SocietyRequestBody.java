package com.unswsoc.backend.society;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record SocietyRequestBody(
		@NotBlank @Size(max = 100) String name,
		@NotBlank @Size(max = 1000) String description,
		@NotBlank @Size(max = 50) String category) {}
