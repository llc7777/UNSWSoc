package com.unswsoc.backend.controller;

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

@RestController
@RequestMapping("/executive/societies/{societyId}/profile")
public class SocietyProfileController {

	private final SocietyProfileService profiles;

	public SocietyProfileController(SocietyProfileService profiles) {
		this.profiles = profiles;
	}

	@GetMapping
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Read the society profile for editing (this society's executives only)")
	public SocietyDetailResponse get(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId) {
		return profiles.get(userId, societyId);
	}

	@PutMapping
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Replace the society description, category and links (this society's executives only)")
	public SocietyDetailResponse update(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @Valid @RequestBody UpdateSocietyProfileRequest request) {
		return profiles.update(userId, societyId, request);
	}
}
