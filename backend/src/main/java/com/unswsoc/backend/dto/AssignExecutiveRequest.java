package com.unswsoc.backend.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record AssignExecutiveRequest(@NotNull UUID membershipId, @NotBlank @Size(max = 50) String title) {}
