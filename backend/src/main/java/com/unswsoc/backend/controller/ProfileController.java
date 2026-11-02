package com.unswsoc.backend.controller;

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

@RestController
public class ProfileController {

	private final UserService users;

	public ProfileController(UserService users) {
		this.users = users;
	}

	@PutMapping("/me/display-name")
	@Operation(summary = "Choose the name executives see instead of your student number")
	public DisplayNameResponse changeDisplayName(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@Valid @RequestBody DisplayNameRequest body) {
		return new DisplayNameResponse(users.changeDisplayName(userId, body.displayName()));
	}
}
