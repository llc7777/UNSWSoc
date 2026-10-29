package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.AssignExecutiveRequest;
import com.unswsoc.backend.dto.SocietyExecutiveResponse;
import com.unswsoc.backend.service.ExecutiveService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/societies/{societyId}/executives")
public class ExecutiveController {

	private final ExecutiveService executives;

	public ExecutiveController(ExecutiveService executives) {
		this.executives = executives;
	}

	@GetMapping
	@Operation(summary = "List the society's executives and their titles (executives only)")
	public List<SocietyExecutiveResponse> list(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return executives.list(userId, societyId).stream()
				.map(assignment -> SocietyExecutiveResponse.from(assignment, userId))
				.toList();
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Make an active member an executive with a title (president only)")
	public SocietyExecutiveResponse assign(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@Valid @RequestBody AssignExecutiveRequest body) {
		return SocietyExecutiveResponse.from(executives.assign(userId, societyId, body), userId);
	}

	@DeleteMapping("/{assignmentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Remove an executive role, except the last president (president only)")
	public void remove(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID assignmentId) {
		executives.remove(userId, societyId, assignmentId);
	}
}
