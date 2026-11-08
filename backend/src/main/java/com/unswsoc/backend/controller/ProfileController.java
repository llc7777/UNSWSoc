package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;

import java.util.UUID;

import com.unswsoc.backend.dto.DisplayNameRequest;
import com.unswsoc.backend.dto.DisplayNameResponse;
import com.unswsoc.backend.service.UserService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "My profile", description = "Minimal profile fields controlled by the signed-in student.")
@RestController
public class ProfileController {

	private final UserService users;

	public ProfileController(UserService users) {
		this.users = users;
	}

	@PutMapping("/me/display-name")
	@Operation(summary = "Change my display name",
			description = "Updates only the signed-in account. The display name must satisfy the documented length and content validation.")
	public DisplayNameResponse changeDisplayName(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@Valid @RequestBody DisplayNameRequest body) {
		return new DisplayNameResponse(users.changeDisplayName(userId, body.displayName()));
	}
}
