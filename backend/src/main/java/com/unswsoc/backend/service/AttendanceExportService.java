package com.unswsoc.backend.service;

import java.time.Clock;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.dto.AttendanceExport;
import com.unswsoc.backend.dto.AttendanceExportRow;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.exception.EventCancelledException;
import com.unswsoc.backend.exception.EventNotEndedException;
import com.unswsoc.backend.exception.EventNotFoundException;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.EventRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * An ended event's attendance, for a society executive to submit with an Arc grant application. Only attendees
 * whose check-in was verified with a credential are included, latest check-in first.
 */
@Service
public class AttendanceExportService {

	private final AccessPolicy access;
	private final EventRepository events;
	private final AttendanceRecordRepository attendance;
	private final Clock clock;

	public AttendanceExportService(AccessPolicy access, EventRepository events, AttendanceRecordRepository attendance,
			Clock clock) {
		this.access = access;
		this.events = events;
		this.attendance = attendance;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public AttendanceExport export(UUID executiveId, UUID societyId, UUID eventId) {
		access.requireExecutiveOf(executiveId, societyId);
		Event event = events.findById(eventId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new EventNotFoundException(eventId));
		if (event.getStatus() == EventStatus.CANCELLED) {
			throw new EventCancelledException();
		}
		if (event.getEndsAt().isAfter(clock.instant())) {
			throw new EventNotEndedException();
		}
		List<AttendanceExportRow> attendees = attendance
				.findAllByEventIdAndVerificationResultIsNotNullOrderByCheckedInAtDesc(eventId).stream()
				.map(record -> new AttendanceExportRow(record.getUser().getDisplayName(),
						record.getUser().getStudentId(), record.getCheckedInAt()))
				.toList();
		return new AttendanceExport(event.getId(), event.getTitle(), event.getSlug(), event.getEndsAt(), attendees);
	}
}
