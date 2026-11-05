package com.unswsoc.backend.controller;

import java.util.UUID;

import com.unswsoc.backend.dto.AttendanceExport;
import com.unswsoc.backend.service.AttendanceExportService;
import com.unswsoc.backend.service.AttendanceSpreadsheet;
import io.swagger.v3.oas.annotations.Operation;
import org.springframework.http.CacheControl;
import org.springframework.http.ContentDisposition;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** An ended event's verified attendance for an Arc grant application. This society's executives only. */
@RestController
public class AttendanceExportController {

	private final AttendanceExportService exports;

	public AttendanceExportController(AttendanceExportService exports) {
		this.exports = exports;
	}

	@GetMapping("/societies/{societyId}/events/{eventId}/attendance/export")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Verified attendees of an ended event, with the total (this society's executives only)")
	public ResponseEntity<AttendanceExport> export(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		// Names and zIDs, so no copies are kept by browsers or proxies
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(exports.export(userId, societyId, eventId));
	}

	@GetMapping("/societies/{societyId}/events/{eventId}/attendance/export.xlsx")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "The same attendance as an Excel spreadsheet (this society's executives only)")
	public ResponseEntity<byte[]> spreadsheet(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		AttendanceExport export = exports.export(userId, societyId, eventId);
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.contentType(MediaType.parseMediaType(AttendanceSpreadsheet.CONTENT_TYPE))
				.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
						.filename(export.eventSlug() + "-attendance.xlsx").build().toString())
				.body(AttendanceSpreadsheet.write(export));
	}
}
