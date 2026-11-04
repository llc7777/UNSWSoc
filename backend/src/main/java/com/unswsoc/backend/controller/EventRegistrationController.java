package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.dto.MyEventResponse;
import com.unswsoc.backend.service.EventRegistrationService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/** H18CBANANA-22: students register for events, and see the ones they registered for. */
@RestController
public class EventRegistrationController {

	private final EventRegistrationService registrations;

	public EventRegistrationController(EventRegistrationService registrations) {
		this.registrations = registrations;
	}

	@PostMapping("/societies/{societyId}/events/{eventId}/registrations")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Register the signed-in student for an event (members only events need an active membership)")
	public EventResponse register(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		return registrations.register(userId, societyId, eventId);
	}

	@GetMapping("/me/events")
	@Operation(summary = "The signed-in student's registered events that have not ended, cancelled ones included")
	public List<MyEventResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return registrations.mine(userId);
	}
}
