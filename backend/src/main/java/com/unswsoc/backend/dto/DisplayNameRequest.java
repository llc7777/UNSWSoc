package com.unswsoc.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** PUT /me/display-name. The full rules are checked by User.changeDisplayName. */
public record DisplayNameRequest(@NotBlank @Size(max = 100) String displayName) {}
