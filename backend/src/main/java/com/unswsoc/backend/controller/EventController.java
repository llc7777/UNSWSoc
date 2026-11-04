package com.unswsoc.backend.controller;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.EventResponse;
import com.unswsoc.backend.service.EventService;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** H18CBANANA-21: society events. */
@RestController
@RequestMapping("/societies/{societyId}/events")
public class EventController {

	private final EventService events;

	public EventController(EventService events) {
		this.events = events;
	}

	@GetMapping
	@Operation(summary = "List an approved society's events, soonest first (any signed-in student)")
	public List<EventResponse> list(@PathVariable UUID societyId) {
		return events.list(societyId);
	}
}
