package com.unswsoc.backend.service;

import java.util.Optional;
import java.util.UUID;

/**
 * Wallet proofs that a voter showed their membership credential for one vote (H18CBANANA-27).
 * Kept as an interface so ballot rules can be tested without Redis.
 */
public interface VotingProofs {

	/** Takes the voter's verified proof for this vote, if there is one, so it can back only one ballot. */
	Optional<UUID> consume(UUID voterId, UUID voteId, UUID currentCredentialReference);

	/** Holds a verified proof for this voter and vote until it backs a ballot or runs out. */
	void record(UUID voterId, UUID voteId, UUID verificationId, UUID credentialReference);
}
