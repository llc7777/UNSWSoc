package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** An ended event's verified attendance, for the export page and its spreadsheet. */
public record AttendanceExport(
		UUID eventId,
		String eventTitle,
		String eventSlug,
		Instant endsAt,
		List<AttendanceExportRow> attendees) {

	/** Worked out from the rows, so the total can never disagree with them. */
	public int total() {
		return attendees.size();
	}
}
