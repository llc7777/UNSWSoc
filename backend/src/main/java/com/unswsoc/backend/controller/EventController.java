package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.EventRequest;
import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** H18CBANANA-21: society events. */
@Tag(name = "Events", description = "Society event discovery and society-scoped executive management.")
@RestController
@RequestMapping("/societies/{societyId}/events")
public class EventController {

	private final EventService events;

	public EventController(EventService events) {
		this.events = events;
	}

	@PostMapping
	@ResponseStatus(HttpStatus.CREATED)
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Create a society event",
			description = "Only this society's executives. The society must be approved; the event starts in the future and ends after it "
					+ "starts.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Event created.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation."),
				@ApiResponse(responseCode = "409", description = "The society is suspended.")
			})
	public EventResponse create(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @Valid @RequestBody EventRequest body) {
		return events.create(userId, societyId, body);
	}

	@PutMapping("/{eventId}")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Edit a society event before it starts",
			description = "Only this society's executives. Capacity cannot fall below current registrations; members-only access cannot exclude "
					+ "existing registrants.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or event does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The society is suspended, the event is started or cancelled, or existing nonmembers prevent a members-only change.")
			})
	public EventResponse update(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId, @Valid @RequestBody EventRequest body) {
		return events.update(userId, societyId, eventId, body);
	}

	@PostMapping("/{eventId}/cancel")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Cancel a society event before it starts",
			description = "Only this society's executives. Cancelling preserves the event and its registration history; repeating a completed cancellation succeeds.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or event does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The society is suspended, or an uncancelled event has already started.")
			})
	public EventResponse cancel(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		return events.cancel(userId, societyId, eventId);
	}

	@GetMapping
	@Operation(summary = "List a society's published events",
			description = "Any signed-in student may read events for an approved or suspended society. Drafts are excluded; events are sorted "
					+ "by start time.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society does not exist or is not available for this operation.")
			})
	public List<EventResponse> list(@PathVariable UUID societyId) {
		return events.list(societyId);
	}
}
