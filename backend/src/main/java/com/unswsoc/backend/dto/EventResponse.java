package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventEligibility;
import com.unswsoc.backend.entity.EventStatus;

/** An event as its society's pages show it. registeredCount is how many places are taken. */
public record EventResponse(
		UUID eventId,
		UUID societyId,
		String title,
		String location,
		Instant startsAt,
		Instant endsAt,
		int capacity,
		EventEligibility eligibility,
		EventStatus status,
		long registeredCount) {

	public static EventResponse from(Event event, long registeredCount) {
		return new EventResponse(event.getId(), event.getSociety().getId(), event.getTitle(), event.getLocation(),
				event.getStartsAt(), event.getEndsAt(), event.getCapacity(), event.getEligibility(),
				event.getStatus(), registeredCount);
	}
}
