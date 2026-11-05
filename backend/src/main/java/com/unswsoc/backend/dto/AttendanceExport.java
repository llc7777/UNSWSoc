package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An ended event's verified attendance, for the export page and its spreadsheet. total is the number of rows. */
public record AttendanceExport(
		UUID eventId,
		String eventTitle,
		String eventSlug,
		Instant endsAt,
		int total,
		List<AttendanceExportRow> attendees) {

	public AttendanceExport(UUID eventId, String eventTitle, String eventSlug, Instant endsAt,
			List<AttendanceExportRow> attendees) {
		this(eventId, eventTitle, eventSlug, endsAt, attendees.size(), attendees);
	}
}
