package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.ZoneOffset;

import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.BallotService;
import com.unswsoc.backend.service.MembershipHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.transaction.support.TransactionOperations;

/**
 * Credential failures for the voting proof (H18CBANANA-27), the Voting column of #36's coverage table.
 * Every failure leaves no proof behind, so no ballot can be cast on it.
 */
class VotingProofCredentialFailureTest {

	private static final java.time.Instant NOW = VotingProofServiceTest.NOW;

	private final RedisMembershipProofStore store = mock(RedisMembershipProofStore.class);
	private final CredWorksMembershipProofClient provider = mock(CredWorksMembershipProofClient.class);
	private final RedisVotingProofs proofs = mock(RedisVotingProofs.class);
	private final BallotService ballots = mock(BallotService.class);
	private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
	private final CredentialVerificationResultRepository verifications =
			mock(CredentialVerificationResultRepository.class);

	private VotingProofService service(MembershipProofProperties config) {
		return new VotingProofService(config, store, provider, proofs, ballots, mock(MembershipRepository.class),
				mock(MembershipHistory.class), mock(UserRepository.class), verifications, TransactionOperations.withoutTransaction(), checkLog,
				Clock.fixed(NOW, ZoneOffset.UTC));
	}

	@BeforeEach
	void eligibleVoter() {
		Vote vote = mock(Vote.class);
		when(vote.getEligibilityCutoff()).thenReturn(NOW.minusSeconds(86_400));
		when(ballots.requireEligible(VotingProofServiceTest.VOTER, VotingProofServiceTest.SOCIETY,
				VotingProofServiceTest.VOTE)).thenReturn(vote);
		when(store.release(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(true);
	}

	private MembershipProofResult check(MembershipProofProperties config) {
		return service(config).result(VotingProofServiceTest.VOTER, VotingProofServiceTest.SOCIETY,
				VotingProofServiceTest.VOTE, VotingProofServiceTest.REQUEST);
	}

	private void nothingRecorded() {
		verify(proofs, never()).record(any(), any(), any(), any());
		verify(verifications, never()).save(any());
	}

	@Test
	void providerRestartEndsTheProofWithoutCreatingVotingPermission() {
		var claim = CredWorksMembershipProofClientTest.claim();
		when(store.claim(any(), any(), any(), any(), any())).thenReturn(claim);
		when(provider.result(VotingProofServiceTest.REQUEST, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
				MembershipProofResult.Status.EXPIRED, "PROVIDER_SESSION_LOST", null, null));
		var result = check(CredWorksMembershipProofClientTest.CONFIG);
		assertThat(result.status()).isEqualTo(MembershipProofResult.Status.EXPIRED);
		assertThat(result.reasonCode()).isEqualTo("PROVIDER_SESSION_LOST");
		verify(store).release(eq(VotingProofServiceTest.VOTER), eq(VotingProofServiceTest.VOTE),
				eq(VotingProofServiceTest.REQUEST), eq(claim.fence()), any(), eq(true));
		nothingRecorded();
		verifyNoInteractions(checkLog);
	}

	private void refusalLogged(String reason) {
		verify(checkLog).record(CredentialCheckAction.VOTING_ELIGIBILITY, CredentialCheckResult.REFUSED, reason,
				VotingProofServiceTest.VOTER, VotingProofServiceTest.SOCIETY, null);
	}

	@ParameterizedTest(name = "{0} -> {1} {2}")
	@CsvSource({
		"EXPIRED,             REFUSED,     FRESHNESS_CHECK_FAILED",
		"REVOKED,             REFUSED,     STATUS_CHECK_FAILED",
		"WRONG_SOCIETY,       REFUSED,     SOCIETY_MISMATCH",
		"INVALID,             REFUSED,     RESULT_INVALID",
		"SERVICE_UNAVAILABLE, UNAVAILABLE, PROVIDER_UNAVAILABLE",
	})
	void refusedCredentialLeavesNoProof(String outcome, MembershipProofResult.Status status, String reason) {
		when(store.claim(any(), any(), any(), any(), any())).thenReturn(VotingProofServiceTest.answered(outcome));

		MembershipProofResult result = check(VotingProofServiceTest.SIMULATED);

		assertThat(result.status()).isEqualTo(status);
		assertThat(result.reasonCode()).isEqualTo(reason);
		nothingRecorded();
		// A refusal is logged once with its reason. An unreachable provider is not a verdict, so it is not logged.
		if (status == MembershipProofResult.Status.REFUSED) {
			refusalLogged(reason);
		} else {
			verifyNoInteractions(checkLog);
		}
	}

	@ParameterizedTest(name = "provider refuses with {0}")
	@CsvSource({"ISSUER_NOT_AUTHORIZED", "INVALID_SIGNATURE", "BINDING_CHECK_FAILED"})
	void untrustedOrTamperedCredentialLeavesNoProof(String code) {
		var claim = CredWorksMembershipProofClientTest.claim();
		when(store.claim(any(), any(), any(), any(), any())).thenReturn(claim);
		when(provider.result(eq(VotingProofServiceTest.REQUEST), eq(claim)))
				.thenReturn(CredWorksMembershipProofClient.refused(code));

		MembershipProofResult result = check(CredWorksMembershipProofClientTest.CONFIG);

		assertThat(result.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
		assertThat(result.reasonCode()).isEqualTo(code);
		nothingRecorded();
		refusalLogged(code);
	}

	@Test
	void timedOutRequestLeavesNoProof() {
		when(store.claim(any(), any(), any(), any(), any()))
				.thenReturn(new RedisMembershipProofStore.Claim("EXPIRED", null, null, null, null, null, null, null));

		MembershipProofResult result = check(VotingProofServiceTest.SIMULATED);

		assertThat(result.status()).isEqualTo(MembershipProofResult.Status.EXPIRED);
		assertThat(result.reasonCode()).isEqualTo("SESSION_EXPIRED");
		nothingRecorded();
		verifyNoInteractions(checkLog);
	}

	@Test
	void replayedResultIsNotVerifiedAgain() {
		// A request that already finished is no longer CLAIMED, so asking again can't mint a second proof
		when(store.claim(any(), any(), any(), any(), any()))
				.thenReturn(new RedisMembershipProofStore.Claim("COMPLETED", null, null, null, null, null, null, null));

		MembershipProofResult result = check(VotingProofServiceTest.SIMULATED);

		assertThat(result.status()).isNotEqualTo(MembershipProofResult.Status.VERIFIED);
		nothingRecorded();
		verifyNoInteractions(provider, checkLog);
	}
}
