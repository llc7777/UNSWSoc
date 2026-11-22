package com.unswsoc.backend.controller;

import io.swagger.v3.oas.annotations.tags.Tag;
import io.swagger.v3.oas.annotations.responses.ApiResponse;
import io.swagger.v3.oas.annotations.media.Content;
import io.swagger.v3.oas.annotations.media.Schema;
import io.swagger.v3.oas.annotations.headers.Header;

import java.util.UUID;

import com.unswsoc.backend.config.RequestIdFilter;
import com.unswsoc.backend.dto.AttendanceExport;
import com.unswsoc.backend.dto.AttendanceExportPage;
import com.unswsoc.backend.service.AttendanceExportService;
import com.unswsoc.backend.service.AttendanceSpreadsheet;
import io.swagger.v3.oas.annotations.Operation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
@Tag(name = "Attendance exports", description = "Society-scoped executive export of ended events' verified attendance.")
@RestController
public class AttendanceExportController {

	private static final Logger log = LoggerFactory.getLogger(AttendanceExportController.class);

	private final AttendanceExportService exports;

	public AttendanceExportController(AttendanceExportService exports) {
		this.exports = exports;
	}

	@GetMapping("/societies/{societyId}/events/{eventId}/attendance/export")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Read an ended event's verified attendance",
			description = "Only this society's executives. Contains attendee display names and check-in times; the response is not cached.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Request completed successfully.", useReturnTypeSchema = true),
				@ApiResponse(responseCode = "404", description = "The society or event does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The event is cancelled or has not ended.")
			})
	public ResponseEntity<AttendanceExportPage> export(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		// Attendees' names, so no copies are kept by browsers or proxies
		return ResponseEntity.ok().cacheControl(CacheControl.noStore())
				.body(AttendanceExportPage.from(exports.export(userId, societyId, eventId)));
	}

	@GetMapping("/societies/{societyId}/events/{eventId}/attendance/export.xlsx")
	@PreAuthorize("@access.requireExecutiveOf(#societyId)")
	@Operation(summary = "Download an ended event's attendance spreadsheet",
			description = "Only this society's executives. Downloads an XLSX attachment containing names and student identifiers; responses "
					+ "must not be cached.",
			responses = {
				@ApiResponse(responseCode = "200", description = "Attendance workbook attachment.",
						content = @Content(mediaType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
								schema = @Schema(type = "string", format = "binary")),
						headers = @Header(name = "Content-Disposition",
								description = "Attachment with the event attendance workbook filename",
								schema = @Schema(type = "string"))),
				@ApiResponse(responseCode = "404", description = "The society or event does not exist in the requested scope."),
				@ApiResponse(responseCode = "409", description = "The event is cancelled or has not ended.")
			})
	public ResponseEntity<byte[]> spreadsheet(@AuthenticationPrincipal(expression = "userId()") UUID userId,
			@PathVariable UUID societyId, @PathVariable UUID eventId) {
		AttendanceExport export = exports.export(userId, societyId, eventId);
		// A file of names and zIDs leaves the portal: record who took it, never what is in it
		log.info("event=attendance_export userId={} societyId={} eventId={} rows={} requestId={}",
				userId, societyId, eventId, export.total(), RequestIdFilter.current());
		return ResponseEntity.ok()
				.cacheControl(CacheControl.noStore())
				.contentType(MediaType.parseMediaType(AttendanceSpreadsheet.CONTENT_TYPE))
				.header(HttpHeaders.CONTENT_DISPOSITION, ContentDisposition.attachment()
						.filename(export.eventSlug() + "-attendance.xlsx").build().toString())
				.body(AttendanceSpreadsheet.write(export));
	}
}
