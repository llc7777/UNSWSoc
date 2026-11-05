package com.unswsoc.backend.service;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/** Stands in for the wallet proof in ballot tests: a proof allowed for a voter and vote can be taken once. */
class FakeVotingProofs implements VotingProofs {

	private final Map<String, BoundProof> allowed = new ConcurrentHashMap<>();

	void allow(UUID voterId, UUID voteId, UUID verificationId, UUID credentialReference) {
		allowed.put(voterId + ":" + voteId, new BoundProof(verificationId, credentialReference));
	}

	@Override
	public Optional<UUID> consume(UUID voterId, UUID voteId, UUID currentCredentialReference) {
		return Optional.ofNullable(allowed.remove(voterId + ":" + voteId))
				.filter(proof -> proof.credentialReference().equals(currentCredentialReference))
				.map(BoundProof::verificationId);
	}

	@Override
	public void record(UUID voterId, UUID voteId, UUID verificationId, UUID credentialReference) {
		allow(voterId, voteId, verificationId, credentialReference);
	}

	private record BoundProof(UUID verificationId, UUID credentialReference) { }
}
