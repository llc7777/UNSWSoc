package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.RejectSocietyRequest;
import com.unswsoc.backend.dto.SocietyResponse;
import com.unswsoc.backend.dto.SuspendSocietyRequest;
import com.unswsoc.backend.service.SocietyService;
import com.unswsoc.backend.service.SocietySuspensionService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/admin/societies")
public class AdminSocietyController {

	private final SocietyService societies;
	private final SocietySuspensionService suspensions;

	public AdminSocietyController(SocietyService societies, SocietySuspensionService suspensions) {
		this.societies = societies;
		this.suspensions = suspensions;
	}

	@GetMapping
	@Operation(summary = "List approved and suspended societies, by name")
	public List<SocietyResponse> manageable(@AuthenticationPrincipal(expression = "userId()") UUID adminId) {
		return suspensions.manageable(adminId).stream().map(SocietyResponse::from).toList();
	}

	@GetMapping("/pending")
	@Operation(summary = "List pending society requests, oldest first")
	public List<SocietyResponse> pending(@AuthenticationPrincipal(expression = "userId()") UUID adminId) {
		return societies.pending(adminId).stream().map(SocietyResponse::from).toList();
	}

	@PostMapping("/{societyId}/approve")
	@Operation(summary = "Approve a pending society request")
	public SocietyResponse approve(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId, @PathVariable UUID societyId) {
		return SocietyResponse.from(societies.approve(adminId, societyId));
	}

	@PostMapping("/{societyId}/reject")
	@Operation(summary = "Reject a pending society request with a reason")
	public SocietyResponse reject(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId,
			@PathVariable UUID societyId,
			@Valid @RequestBody RejectSocietyRequest body) {
		return SocietyResponse.from(societies.reject(adminId, societyId, body.reason()));
	}

	@PostMapping("/{societyId}/suspend")
	@Operation(summary = "Suspend an approved society with a reason its executives can see")
	public SocietyResponse suspend(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId,
			@PathVariable UUID societyId,
			@Valid @RequestBody SuspendSocietyRequest body) {
		return SocietyResponse.from(suspensions.suspend(adminId, societyId, body.reason()));
	}

	@PostMapping("/{societyId}/reactivate")
	@Operation(summary = "Reactivate a suspended society")
	public SocietyResponse reactivate(
			@AuthenticationPrincipal(expression = "userId()") UUID adminId, @PathVariable UUID societyId) {
		return SocietyResponse.from(suspensions.reactivate(adminId, societyId));
	}
}
