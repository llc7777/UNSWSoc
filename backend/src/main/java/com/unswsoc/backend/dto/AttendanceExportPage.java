package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * What the attendance export page shows before the download: names and check-in times only. zIDs stay out of the
 * page and are only in the spreadsheet, the one place Arc needs them.
 */
public record AttendanceExportPage(
		UUID eventId,
		String eventTitle,
		String eventSlug,
		Instant endsAt,
		int total,
		List<Attendee> attendees) {

	public record Attendee(String displayName, Instant checkedInAt) {}

	public static AttendanceExportPage from(AttendanceExport export) {
		return new AttendanceExportPage(export.eventId(), export.eventTitle(), export.eventSlug(), export.endsAt(),
				export.total(), export.attendees().stream()
						.map(row -> new Attendee(row.displayName(), row.checkedInAt()))
						.toList());
	}
}
