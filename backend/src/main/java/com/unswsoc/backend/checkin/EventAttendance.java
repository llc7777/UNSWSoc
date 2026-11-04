package com.unswsoc.backend.checkin;

import java.time.Instant;
import java.util.UUID;

public record EventAttendance(UUID attendanceId, String displayName, Instant checkedInAt) { }
