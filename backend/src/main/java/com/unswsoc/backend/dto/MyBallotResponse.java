package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

/** Whether the signed-in member has voted. Never says which option they chose (H18CBANANA-27). */
public record MyBallotResponse(UUID voteId, boolean voted, Instant castAt) {}
