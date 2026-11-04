package com.unswsoc.backend.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stands in for the wallet proof in ballot tests: a proof allowed for a voter and vote can be taken once. */
class FakeVotingProofs implements VotingProofs {

	private final Map<String, UUID> allowed = new ConcurrentHashMap<>();

	void allow(UUID voterId, UUID voteId, UUID verificationId) {
		allowed.put(voterId + ":" + voteId, verificationId);
	}

	@Override
	public Optional<UUID> consume(UUID voterId, UUID voteId) {
		return Optional.ofNullable(allowed.remove(voterId + ":" + voteId));
	}

	@Override
	public void record(UUID voterId, UUID voteId, UUID verificationId) {
		allow(voterId, voteId, verificationId);
	}
}
