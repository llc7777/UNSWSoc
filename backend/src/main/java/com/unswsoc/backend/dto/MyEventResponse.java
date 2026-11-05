package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventStatus;

/**
 * An event the student registered for, on their dashboard. changedAt says when an executive last edited or
 * cancelled it, so the dashboard can point out a change made after they registered (H18CBANANA-21).
 */
public record MyEventResponse(
		UUID eventId,
		UUID societyId,
		String societyName,
		String title,
		String location,
		Instant startsAt,
		Instant endsAt,
		EventStatus status,
		Instant changedAt,
		Instant registeredAt) {

	public static MyEventResponse from(EventRegistration registration) {
		var event = registration.getEvent();
		return new MyEventResponse(event.getId(), event.getSociety().getId(), event.getSociety().getName(),
				event.getTitle(), event.getLocation(), event.getStartsAt(), event.getEndsAt(), event.getStatus(),
				event.getChangedAt(), registration.getRegisteredAt());
	}
}
