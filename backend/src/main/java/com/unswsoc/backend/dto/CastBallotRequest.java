package com.unswsoc.backend.dto;

import java.util.UUID;

import jakarta.validation.constraints.NotNull;

/** POST /societies/{societyId}/votes/{voteId}/ballots (H18CBANANA-27). */
public record CastBallotRequest(@NotNull UUID optionId) {}
