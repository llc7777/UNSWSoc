package com.unswsoc.backend.dto;

import java.util.List;

import com.unswsoc.backend.entity.SocietyCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateSocietyProfileRequest(
		@NotBlank @Size(max = 2000) String description,
		SocietyCategory category,
		@NotNull @Size(max = 5) List<@NotNull @Valid SocietyLinkRequest> links) {}
