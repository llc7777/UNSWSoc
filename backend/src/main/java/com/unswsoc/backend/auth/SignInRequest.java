package com.unswsoc.backend.auth;

import jakarta.validation.constraints.NotBlank;

/** Swap for the real wallet/QR payload from H18CBANANA-4. */
public record SignInRequest(@NotBlank String presentation) {}
