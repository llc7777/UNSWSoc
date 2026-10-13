package com.unswsoc.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectSocietyRequest(@NotBlank @Size(max = 500) String reason) {}
