package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.RejectSocietyRequest;
import com.unswsoc.backend.dto.SocietyResponse;
import com.unswsoc.backend.service.SocietyService;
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

	public AdminSocietyController(SocietyService societies) {
		this.societies = societies;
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
}
