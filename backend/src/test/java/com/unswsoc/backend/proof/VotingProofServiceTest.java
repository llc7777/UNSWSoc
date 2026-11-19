package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.exception.BallotRefusal;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.BallotService;
import com.unswsoc.backend.service.MembershipHistory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.server.ResponseStatusException;

/** The voter's own wallet proof before a ballot (H18CBANANA-27), in test mode. */
class VotingProofServiceTest {

	static final Instant NOW = Instant.parse("2026-11-02T00:00:00Z");
	static final UUID VOTER = UUID.randomUUID();
	static final UUID SOCIETY = UUID.randomUUID();
	static final UUID VOTE = UUID.randomUUID();
	static final UUID MEMBERSHIP = UUID.randomUUID();
	static final String REQUEST = UUID.randomUUID().toString();
	static final MembershipProofProperties SIMULATED = new MembershipProofProperties("simulated", null, null,
			null, null, null, null, null, null, null, null, null);

	private final RedisMembershipProofStore store = mock(RedisMembershipProofStore.class);
	private final CredWorksMembershipProofClient provider = mock(CredWorksMembershipProofClient.class);
	private final RedisVotingProofs proofs = mock(RedisVotingProofs.class);
	private final BallotService ballots = mock(BallotService.class);
	private final MembershipRepository memberships = mock(MembershipRepository.class);
	private final MembershipHistory history = mock(MembershipHistory.class);
	private final UserRepository users = mock(UserRepository.class);
	private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
	private final CredentialVerificationResultRepository verifications =
			mock(CredentialVerificationResultRepository.class);
	private final VotingProofService service = new VotingProofService(SIMULATED, store, provider, proofs, ballots,
			memberships, history, users, verifications, TransactionOperations.withoutTransaction(), checkLog,
			Clock.fixed(NOW, ZoneOffset.UTC));

	private final UUID savedProof = UUID.randomUUID();

	@BeforeEach
	void eligibleVoterWithAnsweredRequest() {
		Vote vote = mock(Vote.class);
		when(vote.getEligibilityCutoff()).thenReturn(NOW.minusSeconds(86_400));
		when(ballots.requireEligible(VOTER, SOCIETY, VOTE)).thenReturn(vote);
		when(store.release(eq(VOTER), eq(VOTE), eq(REQUEST), any(), any(), anyBoolean())).thenReturn(true);
		CredentialVerificationResult saved = mock(CredentialVerificationResult.class);
		when(saved.getId()).thenReturn(savedProof);
		when(verifications.save(any())).thenReturn(saved);
		when(users.getReferenceById(VOTER)).thenReturn(mock(User.class));
		// A mock doesn't read history, so answer as a single unbroken run from joinedAt would
		when(history.memberSinceBy(any(), any(), any())).thenAnswer(call ->
				!call.<Membership>getArgument(0).getJoinedAt().isAfter(call.getArgument(2)));
	}

	static RedisMembershipProofStore.Claim answered(String outcome) {
		return new RedisMembershipProofStore.Claim("CLAIMED", "fence", NOW.minusSeconds(10), NOW.plusSeconds(110),
				"", "", outcome, MEMBERSHIP.toString());
	}

	private void walletAnswers(String outcome) {
		when(store.claim(eq(VOTER), eq(VOTE), eq(REQUEST), any(), any())).thenReturn(answered(outcome));
	}

	private Society membership(UUID holder, UUID society, MembershipStatus status, Instant joinedAt) {
		User user = mock(User.class);
		when(user.getId()).thenReturn(holder);
		when(user.getStatus()).thenReturn(UserStatus.ACTIVE);
		Society club = mock(Society.class);
		when(club.getId()).thenReturn(society);
		when(club.getStatus()).thenReturn(SocietyStatus.APPROVED);
		Membership member = mock(Membership.class);
		when(member.getUser()).thenReturn(user);
		when(member.getSociety()).thenReturn(club);
		when(member.statusAt(any())).thenReturn(status);
		when(member.getJoinedAt()).thenReturn(joinedAt);
		// A mock doesn't run Membership.isCurrentAt, so say what the real rule gives for this status and start
		when(member.isCurrentAt(any())).thenReturn(status == MembershipStatus.ACTIVE && !joinedAt.isAfter(NOW));
		when(member.getExpiresAt()).thenReturn(NOW.plusSeconds(30 * 86_400));
		when(memberships.findByEffectiveCredentialReference(MEMBERSHIP)).thenReturn(Optional.of(member));
		return club;
	}

	@Test
	void verifiedProofOfTheVotersOwnMembershipIsRecordedForThisVote() {
		membership(VOTER, SOCIETY, MembershipStatus.ACTIVE, NOW.minusSeconds(30 * 86_400));
		walletAnswers("VALID");

		MembershipProofResult result = service.result(VOTER, SOCIETY, VOTE, REQUEST);

		assertThat(result.status()).isEqualTo(MembershipProofResult.Status.VERIFIED);
		verify(proofs).record(VOTER, VOTE, savedProof, MEMBERSHIP);
		verify(checkLog).record(CredentialCheckAction.VOTING_ELIGIBILITY, CredentialCheckResult.PASSED,
				CredentialCheckLog.VERIFIED, VOTER, SOCIETY, null);
	}

	@Test
	void anotherMembersCredentialIsRefused() {
		membership(UUID.randomUUID(), SOCIETY, MembershipStatus.ACTIVE, NOW.minusSeconds(30 * 86_400));
		walletAnswers("VALID");

		MembershipProofResult result = service.result(VOTER, SOCIETY, VOTE, REQUEST);

		assertThat(result.status()).isEqualTo(MembershipProofResult.Status.REFUSED);
		assertThat(result.reasonCode()).isEqualTo("NOT_VOTERS_MEMBERSHIP");
		verify(proofs, never()).record(any(), any(), any(), any());
	}

	@Test
	void membershipFromAnotherSocietyIsRefused() {
		membership(VOTER, UUID.randomUUID(), MembershipStatus.ACTIVE, NOW.minusSeconds(30 * 86_400));
		walletAnswers("VALID");

		assertThat(service.result(VOTER, SOCIETY, VOTE, REQUEST).reasonCode()).isEqualTo("SOCIETY_MISMATCH");
		verify(proofs, never()).record(any(), any(), any(), any());
	}

	@Test
	void membershipOfASuspendedSocietyIsRefused() {
		Society club = membership(VOTER, SOCIETY, MembershipStatus.ACTIVE, NOW.minusSeconds(30 * 86_400));
		when(club.getStatus()).thenReturn(SocietyStatus.SUSPENDED);
		walletAnswers("VALID");

		assertThat(service.result(VOTER, SOCIETY, VOTE, REQUEST).reasonCode()).isEqualTo("SOCIETY_SUSPENDED");
		verify(proofs, never()).record(any(), any(), any(), any());
	}

	@Test
	void eachMembershipProblemHasItsOwnReason() {
		walletAnswers("VALID");

		membership(VOTER, SOCIETY, MembershipStatus.REVOKED, NOW.minusSeconds(30 * 86_400));
		assertThat(service.result(VOTER, SOCIETY, VOTE, REQUEST).reasonCode()).isEqualTo("MEMBERSHIP_REVOKED");

		membership(VOTER, SOCIETY, MembershipStatus.EXPIRED, NOW.minusSeconds(30 * 86_400));
		assertThat(service.result(VOTER, SOCIETY, VOTE, REQUEST).reasonCode()).isEqualTo("MEMBERSHIP_EXPIRED");

		membership(VOTER, SOCIETY, MembershipStatus.ACTIVE, NOW.plusSeconds(3600));
		assertThat(service.result(VOTER, SOCIETY, VOTE, REQUEST).reasonCode()).isEqualTo("MEMBERSHIP_NOT_STARTED");

		membership(VOTER, SOCIETY, MembershipStatus.ACTIVE, NOW.minusSeconds(3600));
		assertThat(service.result(VOTER, SOCIETY, VOTE, REQUEST).reasonCode()).isEqualTo("JOINED_AFTER_CUTOFF");

		verify(proofs, never()).record(any(), any(), any(), any());
	}

	@Test
	void proofIsRecordedBeforeTheRequestIsFinished() {
		membership(VOTER, SOCIETY, MembershipStatus.ACTIVE, NOW.minusSeconds(30 * 86_400));
		walletAnswers("VALID");

		service.result(VOTER, SOCIETY, VOTE, REQUEST);

		InOrder order = inOrder(proofs, store);
		order.verify(proofs).record(VOTER, VOTE, savedProof, MEMBERSHIP);
		order.verify(store).release(eq(VOTER), eq(VOTE), eq(REQUEST), any(), any(), eq(true));
	}

	@Test
	void failedRecordingLeavesTheRequestOpen() {
		membership(VOTER, SOCIETY, MembershipStatus.ACTIVE, NOW.minusSeconds(30 * 86_400));
		walletAnswers("VALID");
		when(verifications.save(any())).thenThrow(new IllegalStateException("database down"));

		MembershipProofResult result = service.result(VOTER, SOCIETY, VOTE, REQUEST);

		assertThat(result.status()).isEqualTo(MembershipProofResult.Status.UNAVAILABLE);
		assertThat(result.reasonCode()).isEqualTo("PROOF_NOT_RECORDED");
		verify(store).release(eq(VOTER), eq(VOTE), eq(REQUEST), any(), any(), eq(false));
		verify(store, never()).release(eq(VOTER), eq(VOTE), eq(REQUEST), any(), any(), eq(true));
		verify(proofs, never()).record(any(), any(), any(), any());
	}

	@Test
	void ineligibleVoterIsRefusedBeforeAnyWalletRequest() {
		when(ballots.requireEligible(VOTER, SOCIETY, VOTE)).thenThrow(new BallotRefusedException(BallotRefusal.JOINED_AFTER_CUTOFF));

		assertThatThrownBy(() -> service.start(VOTER, SOCIETY, VOTE)).isInstanceOf(BallotRefusedException.class);
		verifyNoInteractions(store, provider, proofs);
	}

	@Test
	void requestsAreKeyedByVoterAndVoteNotSociety() {
		when(store.start(eq(VOTER), eq(VOTE), any(), any()))
				.thenReturn(new RedisMembershipProofStore.Allocation("fence", null));

		MembershipProofRequest request = service.start(VOTER, SOCIETY, VOTE);

		assertThat(request.simulated()).isTrue();
		verify(store).start(eq(VOTER), eq(VOTE), any(), any());
		verify(store).publish(eq(VOTER), eq(VOTE), eq("fence"), eq(request.requestId()), any(), any(), any(),
				any(), any(), any());
	}

	@Test
	void aRealVotingCheckAsksOnlyForTheMembershipClaims() {
		VotingProofService real = new VotingProofService(CredWorksMembershipProofClientTest.CONFIG, store, provider,
				proofs, ballots, memberships, history, users, verifications, TransactionOperations.withoutTransaction(), checkLog,
				Clock.fixed(NOW, ZoneOffset.UTC));
		when(store.start(eq(VOTER), eq(VOTE), any(), any()))
				.thenReturn(new RedisMembershipProofStore.Allocation("fence", null));
		when(provider.start(any(), eq(NOW))).thenReturn(new CredWorksMembershipProofClient.Created("session",
				"capability", java.net.URI.create("openid4vp://authorize"), NOW.plusSeconds(120)));

		assertThat(real.start(VOTER, SOCIETY, VOTE).requestedClaims())
				.containsExactly("membership_id", "society_id", "member");
	}

	@Test
	void realModeCannotSimulate() {
		VotingProofService real = new VotingProofService(CredWorksMembershipProofClientTest.CONFIG, store, provider,
				proofs, ballots, memberships, history, users, verifications, TransactionOperations.withoutTransaction(), checkLog,
				Clock.fixed(NOW, ZoneOffset.UTC));

		assertThatThrownBy(() -> real.simulate(VOTER, SOCIETY, VOTE, REQUEST, MembershipProofService.Outcome.VALID))
				.isInstanceOf(ResponseStatusException.class);
		verifyNoInteractions(store, proofs);
	}
}
