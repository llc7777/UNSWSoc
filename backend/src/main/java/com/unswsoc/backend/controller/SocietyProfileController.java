package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.UUID;

import com.unswsoc.backend.dto.SocietyDetailResponse;
import com.unswsoc.backend.dto.UpdateSocietyProfileRequest;
import com.unswsoc.backend.service.SocietyProfileService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@Tag(name = "Society profiles", description = "Society-scoped executive editing of public profile fields.")
@RestController
@RequestMapping("/executive/societies/{societyId}/profile")
public class SocietyProfileController {

	private final SocietyProfileService profiles;

	public SocietyProfileController(SocietyProfileService profiles) {
		this.profiles = profiles;
	}

	@GetMapping
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Read a society profile for editing",
			description = "Only an executive assigned to this society can read the editable profile. The society must be approved.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation.")
			})
	public SocietyDetailResponse get(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId) {
		return profiles.get(userId, societyId);
	}

	@PutMapping
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Replace a society description, category and links",
			description = "Only this society's executives may update its approved profile. Replaces all three fields atomically. Category may "
					+ "be null; links is required, ordered and may be empty, with at most five absolute HTTP(S) links. Saved changes appear "
					+ "on subsequent directory detail reads.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation.")
			})
	public SocietyDetailResponse update(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @Valid @RequestBody UpdateSocietyProfileRequest request) {
		return profiles.update(userId, societyId, request);
	}
}
