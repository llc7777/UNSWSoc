package com.unswsoc.backend.proof;

import java.time.Duration;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.service.VotingProofs;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * A verified voting proof waits in Redis for a few minutes, tied to one voter and one vote (H18CBANANA-27).
 * Taking it deletes it in the same command, so two ballots can never share one proof.
 */
@Component
public class RedisVotingProofs implements VotingProofs {

	static final Duration LIFETIME = Duration.ofMinutes(5);

	private final StringRedisTemplate redis;
	private final String namespace;

	public RedisVotingProofs(StringRedisTemplate redis,
			@Value("${unswsoc.vc.redis-namespace:unswsoc:vc}") String namespace) {
		this.redis = redis;
		this.namespace = namespace;
	}

	@Override
	public void record(UUID voterId, UUID voteId, UUID verificationId, UUID credentialReference) {
		redis.opsForValue().set(key(voterId, voteId), verificationId + ":" + credentialReference, LIFETIME);
	}

	@Override
	public Optional<UUID> consume(UUID voterId, UUID voteId, UUID currentCredentialReference) {
		String value = redis.opsForValue().getAndDelete(key(voterId, voteId));
		if (value == null || currentCredentialReference == null) {
			return Optional.empty();
		}
		String[] parts = value.split(":", -1);
		// Old unbound entries also require a fresh proof after this deployment.
		if (parts.length != 2 || !currentCredentialReference.toString().equals(parts[1])) {
			return Optional.empty();
		}
		try {
			return Optional.of(UUID.fromString(parts[0]));
		} catch (IllegalArgumentException invalid) {
			return Optional.empty();
		}
	}

	private String key(UUID voterId, UUID voteId) {
		return namespace + ":voting-proof:{" + voterId + ":" + voteId + "}";
	}
}
