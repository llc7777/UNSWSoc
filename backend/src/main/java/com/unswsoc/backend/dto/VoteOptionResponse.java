package com.unswsoc.backend.dto;

import java.util.UUID;

import com.unswsoc.backend.entity.VoteOption;

public record VoteOptionResponse(UUID optionId, String label, int position) {

	public static VoteOptionResponse from(VoteOption option) {
		return new VoteOptionResponse(option.getId(), option.getLabel(), option.getPosition());
	}
}
