package com.unswsoc.backend.dto;

import jakarta.validation.constraints.NotBlank;

/** requestId comes from POST /auth/signin/start. */
public record SignInRequest(@NotBlank String requestId) {}
