package com.unswsoc.backend.dto;

import java.time.Instant;

/**
 * One verified attendee in an attendance export for an Arc grant application. Only the fields Arc needs, so the
 * export shares nothing else about the student.
 */
public record AttendanceExportRow(String displayName, String studentId, Instant checkedInAt) {}
