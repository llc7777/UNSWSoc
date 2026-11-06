package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;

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

@Tag(name = "Executive roles", description = "Society-scoped executive lists and president-only role assignments.")
@RestController
@RequestMapping("/societies/{societyId}/executives")
public class ExecutiveController {

	private final ExecutiveService executives;

	public ExecutiveController(ExecutiveService executives) {
		this.executives = executives;
	}

	@GetMapping
	@Operation(summary = "List a society's executives and titles",
			description = "Only an executive assigned to this society may read its management list.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "403", description = "Only this society's executives may read its management list.")
			})
	public List<SocietyExecutiveResponse> list(
			@AuthenticationPrincipal(expression = "userId()") UUID userId, @PathVariable UUID societyId) {
		return executives.list(userId, societyId);
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Assign an executive role to a current member",
			description = "Only this society's president may assign an active member a society-scoped executive role and title.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Executive assignment created.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or scoped membership does not exist."),
				@ApiResponse(responseCode = "409", description = "The member is not current or already has an executive role.")
			})
	public SocietyExecutiveResponse assign(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@Valid @RequestBody AssignExecutiveRequest body) {
		return executives.assign(userId, societyId, body);
	}

	@DeleteMapping("/{assignmentId}")
	@ResponseStatus(HttpStatus.NO_CONTENT)
	@Operation(summary = "Remove a society executive role",
			description = "Only this society's president may remove a scoped assignment. Assign another president before removing the last "
					+ "president.",
			responses = {
				@ApiResponse(responseCode = "204", description = "Executive assignment removed.",
						content = @Content),
				@ApiResponse(responseCode = "404", description = "The society or scoped executive assignment does not exist."),
				@ApiResponse(responseCode = "409", description = "The assignment is the society's last president.")
			})
	public void remove(
			@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId,
			@PathVariable UUID assignmentId) {
		executives.remove(userId, societyId, assignmentId);
	}
}
