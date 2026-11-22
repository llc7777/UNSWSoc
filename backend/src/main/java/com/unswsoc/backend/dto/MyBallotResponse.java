package com.unswsoc.backend.dto;

import java.time.Instant;
import java.util.UUID;

/**
 * Whether the signed-in member has voted, without their choice or a voting timestamp.
 * castAt stays nullable for wire compatibility and is always null.
 */
public record MyBallotResponse(UUID voteId, boolean voted, Instant castAt) {}
