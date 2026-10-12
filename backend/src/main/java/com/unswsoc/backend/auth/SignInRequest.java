package com.unswsoc.backend.auth;

import jakarta.validation.constraints.NotBlank;

/** requestId comes from POST /auth/signin/start. */
public record SignInRequest(@NotBlank String requestId) {}
