package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

class RedisVotingProofsTest {

	private final StringRedisTemplate redis = mock(StringRedisTemplate.class);
	@SuppressWarnings("unchecked")
	private final ValueOperations<String, String> values = mock(ValueOperations.class);
	private final UUID voter = UUID.randomUUID();
	private final UUID vote = UUID.randomUUID();
	private final UUID proof = UUID.randomUUID();
	private final UUID oldCredential = UUID.randomUUID();
	private final UUID renewedCredential = UUID.randomUUID();
	private final String key = "renewal-test:voting-proof:{" + voter + ":" + vote + "}";
	private final RedisVotingProofs proofs = new RedisVotingProofs(redis, "renewal-test");

	@Test
	void cachedProofIsBoundToThePresentedCredentialAndConsumedOnce() {
		when(redis.opsForValue()).thenReturn(values);
		proofs.record(voter, vote, proof, oldCredential);
		verify(values).set(key, proof + ":" + oldCredential, RedisVotingProofs.LIFETIME);
		when(values.getAndDelete(key)).thenReturn(proof + ":" + oldCredential, (String) null);

		assertThat(proofs.consume(voter, vote, oldCredential)).contains(proof);
		assertThat(proofs.consume(voter, vote, oldCredential)).isEmpty();
	}

	@Test
	void aProofVerifiedBeforeRenewalCannotBackABallotAfterActivation() {
		when(redis.opsForValue()).thenReturn(values);
		when(values.getAndDelete(key)).thenReturn(proof + ":" + oldCredential);

		assertThat(proofs.consume(voter, vote, renewedCredential)).isEmpty();
	}

	@Test
	void legacyUnboundAndMalformedEntriesRequireAnotherWalletProof() {
		when(redis.opsForValue()).thenReturn(values);
		when(values.getAndDelete(key)).thenReturn(proof.toString(), "invalid:" + renewedCredential);

		assertThat(proofs.consume(voter, vote, renewedCredential)).isEmpty();
		assertThat(proofs.consume(voter, vote, renewedCredential)).isEmpty();
	}
}
