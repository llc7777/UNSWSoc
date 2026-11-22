package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;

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

/** Students register for events, and see the ones they registered for. */
@Tag(name = "Event registrations", description = "Students manage their own event registrations.")
@RestController
public class EventRegistrationController {

	private final EventRegistrationService registrations;

	public EventRegistrationController(EventRegistrationService registrations) {
		this.registrations = registrations;
	}

	@PostMapping("/societies/{societyId}/events/{eventId}/registrations")
	@ResponseStatus(HttpStatus.CREATED)
	@Operation(summary = "Register for an event",
			description = "Registers the signed-in student. A members-only event also requires a current membership.",
			responses = {
				@ApiResponse(responseCode = "201", description = "Registration created or a cancelled registration restored.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or event does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The society is suspended, the event is closed or full, or the student is already registered.")
			})
	public EventResponse register(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		return registrations.register(userId, societyId, eventId);
	}

	@PostMapping("/societies/{societyId}/events/{eventId}/registration/cancel")
	@Operation(summary = "Cancel my event registration",
			description = "Releases the signed-in student's place until the event starts. Cancellation remains available for a "
					+ "suspended society or cancelled event; repeating a completed cancellation succeeds.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The event or the caller's registration does not exist."),
				@ApiResponse(responseCode = "409", description = "The registration is still active and its uncancelled event has already started.")
			})
	public EventResponse cancel(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		return registrations.cancel(userId, societyId, eventId);
	}

	@GetMapping("/me/events")
	@Operation(summary = "List my upcoming registered events",
			description = "Returns the signed-in student's registrations for events that have not ended, including cancelled events.")
	public List<MyEventResponse> mine(@AuthenticationPrincipal(expression = "userId()") UUID userId) {
		return registrations.mine(userId);
	}
}
