package com.unswsoc.backend.dto;

import java.util.UUID;

/** A society the signed-in user is an executive of, for the My Society page. */
public record ExecutiveSocietyResponse(UUID societyId, String name, long pendingApplications) {}
