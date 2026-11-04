package com.unswsoc.backend.checkin;

import java.time.Instant;

/** Minimal door decision; wallet evidence and provider capabilities are never returned. */
public record EventCheckInResult(String requestId, Status status, String reasonCode, boolean simulated,
        Instant checkedInAt, String attendeeName) {
    public enum Status { PENDING, ADMITTED, ALREADY_CHECKED_IN, REFUSED, EXPIRED, UNAVAILABLE }
}
