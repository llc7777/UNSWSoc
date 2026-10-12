package com.unswsoc.backend.society;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record RejectSocietyBody(@NotBlank @Size(max = 500) String reason) {}
