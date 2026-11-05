package com.unswsoc.backend.controller;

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
	@Operation(summary = "Create an event (this society's executives only)")
	public EventResponse create(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @Valid @RequestBody EventRequest body) {
		return events.create(userId, societyId, body);
	}

	@PutMapping("/{eventId}")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Edit an event until it starts (this society's executives only)")
	public EventResponse update(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId, @Valid @RequestBody EventRequest body) {
		return events.update(userId, societyId, eventId, body);
	}

	@PostMapping("/{eventId}/cancel")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Cancel an event before it starts (this society's executives only)")
	public EventResponse cancel(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		return events.cancel(userId, societyId, eventId);
	}

	@GetMapping
	@Operation(summary = "List an approved society's events, soonest first (any signed-in student)")
	public List<EventResponse> list(@PathVariable UUID societyId) {
		return events.list(societyId);
	}
}
