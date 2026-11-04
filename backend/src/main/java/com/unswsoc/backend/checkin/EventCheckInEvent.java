package com.unswsoc.backend.checkin;

import com.unswsoc.backend.entity.EventStatus;
import java.time.Instant;
import java.util.UUID;

public record EventCheckInEvent(UUID eventId, String title, String location, Instant startsAt, Instant endsAt,
        EventStatus status, boolean running) { }
