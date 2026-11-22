package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;

import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.BallotRefusal;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataIntegrityViolationException;

class BallotServiceUnitTests {

	private static final Instant OPENS = Instant.parse("2026-11-01T00:00:00Z");
	private static final Instant CLOSES = Instant.parse("2026-11-08T00:00:00Z");
	private static final Instant CUTOFF = Instant.parse("2026-10-01T00:00:00Z");
	private static final Instant JUST_BEFORE_CLOSE = CLOSES.minusSeconds(1);
	private static final UUID USER = UUID.randomUUID();
	private static final UUID SOCIETY = UUID.randomUUID();
	private static final UUID VOTE = UUID.randomUUID();
	private static final UUID OPTION = UUID.randomUUID();
	private static final UUID CREDENTIAL = UUID.randomUUID();

	private final AtomicReference<Instant> time = new AtomicReference<>(JUST_BEFORE_CLOSE);
	private final VoteRepository votes = mock(VoteRepository.class);
	private final VoteOptionRepository options = mock(VoteOptionRepository.class);
	private final VoteBallotRepository ballots = mock(VoteBallotRepository.class);
	private final VoteParticipationRepository participations = mock(VoteParticipationRepository.class);
	private final MembershipRepository memberships = mock(MembershipRepository.class);
	private final UserRepository users = mock(UserRepository.class);
	private final RoleAssignmentRepository roleAssignments = mock(RoleAssignmentRepository.class);
	private final CredentialVerificationResultRepository verifications =
			mock(CredentialVerificationResultRepository.class);
	private final VotingProofs proofs = mock(VotingProofs.class);
	private final SocietyRepository societies = mock(SocietyRepository.class);
	private final MembershipHistory history = mock(MembershipHistory.class);
	private final BallotService service = new BallotService(votes, options, ballots, participations, memberships, users,
			verifications, proofs, roleAssignments, societies, history, clockReading(time));
	private final Society society = mock(Society.class);
	private final Vote vote = mock(Vote.class);
	private final Membership membership = mock(Membership.class);
	private final UUID proofId = UUID.randomUUID();

	@BeforeEach
	void openVoteAndEligibleMember() {
		when(society.getStatus()).thenReturn(SocietyStatus.APPROVED);
		when(societies.findSharedById(SOCIETY)).thenReturn(Optional.of(society));
		when(vote.getSociety()).thenReturn(society);
		when(vote.getId()).thenReturn(VOTE);
		when(vote.getStatus()).thenReturn(VoteStatus.OPEN);
		when(vote.getOpensAt()).thenReturn(OPENS);
		when(vote.getClosesAt()).thenReturn(CLOSES);
		when(vote.getEligibilityCutoff()).thenReturn(CUTOFF);
		VoteOption option = mock(VoteOption.class);
		when(option.getVote()).thenReturn(vote);
		when(options.findById(OPTION)).thenReturn(Optional.of(option));
		when(membership.statusAt(any())).thenReturn(MembershipStatus.ACTIVE);
		when(history.memberSinceBy(any(), any(), any())).thenReturn(true);
		when(membership.isCurrentAt(any())).thenReturn(true);
		when(membership.getJoinedAt()).thenReturn(CUTOFF.minusSeconds(86_400));
		when(membership.getEffectiveCredentialReference()).thenReturn(CREDENTIAL);
		when(memberships.findByUserIdAndSocietyId(USER, SOCIETY)).thenReturn(Optional.of(membership));
		when(memberships.findLockedByUserIdAndSocietyId(USER, SOCIETY)).thenReturn(Optional.of(membership));
		when(participations.findByVoteIdAndUserId(VOTE, USER)).thenReturn(Optional.empty());
		User voter = mock(User.class);
		when(users.getReferenceById(USER)).thenReturn(voter);
		CredentialVerificationResult proof = mock(CredentialVerificationResult.class);
		when(proof.getId()).thenReturn(proofId);
		when(proof.getUser()).thenReturn(voter);
		when(proof.getVerificationPurpose()).thenReturn(VerificationPurpose.VOTING_ELIGIBILITY);
		when(proof.getVerificationStatus()).thenReturn(VerificationStatus.VALID);
		when(proofs.consume(USER, VOTE, CREDENTIAL)).thenReturn(Optional.of(proofId));
		when(verifications.findById(proofId)).thenReturn(Optional.of(proof));
		when(participations.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
		when(ballots.saveAndFlush(any())).thenAnswer(call -> call.getArgument(0));
	}

	/** The vote lookup takes the row lock, so the clock moves on while the request waits for it. */
	private void lockHeldUntil(Instant released) {
		when(votes.findByIdAndSocietyId(VOTE, SOCIETY)).thenAnswer(call -> {
			time.set(released);
			return Optional.of(vote);
		});
	}

	@Test
	void ballotWaitingForTheLockPastTheCloseIsRefused() {
		lockHeldUntil(CLOSES.plusSeconds(5));

		assertThatThrownBy(() -> service.cast(USER, SOCIETY, VOTE, OPTION))
				.isInstanceOfSatisfying(BallotRefusedException.class,
						refused -> assertThat(refused.reason()).isEqualTo(BallotRefusal.VOTE_NOT_OPEN));
		verify(participations, never()).saveAndFlush(any());
		verify(ballots, never()).saveAndFlush(any());
	}

	@Test
	void aProofVerifiedBeforeTheSocietyWasSuspendedCannotCastABallot() {
		lockHeldUntil(JUST_BEFORE_CLOSE);
		when(society.getStatus()).thenReturn(SocietyStatus.SUSPENDED);

		assertThatThrownBy(() -> service.cast(USER, SOCIETY, VOTE, OPTION))
				.isInstanceOfSatisfying(BallotRefusedException.class,
						refused -> assertThat(refused.reason()).isEqualTo(BallotRefusal.SOCIETY_SUSPENDED));
		verify(proofs, never()).consume(any(), any(), any());
		verify(participations, never()).saveAndFlush(any());
		verify(ballots, never()).saveAndFlush(any());
	}

	@Test
	void aSuspendedSocietyIsRefusedBeforeTheWalletIsAsked() {
		when(society.getId()).thenReturn(SOCIETY);
		when(society.getStatus()).thenReturn(SocietyStatus.SUSPENDED);
		when(votes.findById(VOTE)).thenReturn(Optional.of(vote));

		assertThatThrownBy(() -> service.requireEligible(USER, SOCIETY, VOTE))
				.isInstanceOfSatisfying(BallotRefusedException.class,
						refused -> assertThat(refused.reason()).isEqualTo(BallotRefusal.SOCIETY_SUSPENDED));
	}

	@Test
	void ballotChecksPostLockTimeWithoutReturningATimestamp() {
		Instant released = JUST_BEFORE_CLOSE.plusMillis(500);
		lockHeldUntil(JUST_BEFORE_CLOSE);
		when(memberships.findLockedByUserIdAndSocietyId(USER, SOCIETY)).thenAnswer(call -> {
			time.set(released);
			return Optional.of(membership);
		});

		assertThat(service.cast(USER, SOCIETY, VOTE, OPTION).castAt()).isNull();
		verify(membership).isCurrentAt(released);
		verify(participations).saveAndFlush(any());
		verify(ballots).saveAndFlush(any());
	}

	@Test
	void duplicateBallotKeyMeansAlreadyVoted() {
		lockHeldUntil(JUST_BEFORE_CLOSE);
		when(participations.saveAndFlush(any())).thenThrow(integrityFailure("uk_vote_participation_vote_user"));

		assertThatThrownBy(() -> service.cast(USER, SOCIETY, VOTE, OPTION))
				.isInstanceOfSatisfying(BallotRefusedException.class,
						refused -> assertThat(refused.reason()).isEqualTo(BallotRefusal.ALREADY_VOTED));
		verify(proofs, never()).record(any(), any(), any(), any());
		verify(ballots, never()).saveAndFlush(any());
	}

	@Test
	void otherIntegrityFailuresAreNotHidden() {
		lockHeldUntil(JUST_BEFORE_CLOSE);
		DataIntegrityViolationException failure = integrityFailure("fk_vote_ballot_option");
		when(ballots.saveAndFlush(any())).thenThrow(failure);

		assertThatThrownBy(() -> service.cast(USER, SOCIETY, VOTE, OPTION)).isSameAs(failure);
	}

	@Test
	void failedSaveGivesTheProofBack() {
		lockHeldUntil(JUST_BEFORE_CLOSE);
		when(ballots.saveAndFlush(any())).thenThrow(integrityFailure("fk_vote_ballot_option"));

		assertThatThrownBy(() -> service.cast(USER, SOCIETY, VOTE, OPTION))
				.isInstanceOf(DataIntegrityViolationException.class);
		verify(proofs).record(USER, VOTE, proofId, CREDENTIAL);
	}

	@Test
	void failingToGiveTheProofBackKeepsTheOriginalError() {
		lockHeldUntil(JUST_BEFORE_CLOSE);
		DataIntegrityViolationException failure = integrityFailure("fk_vote_ballot_option");
		when(ballots.saveAndFlush(any())).thenThrow(failure);
		IllegalStateException redisDown = new IllegalStateException("redis down");
		doThrow(redisDown).when(proofs).record(USER, VOTE, proofId, CREDENTIAL);

		assertThatThrownBy(() -> service.cast(USER, SOCIETY, VOTE, OPTION))
				.isSameAs(failure)
				.satisfies(thrown -> assertThat(thrown.getSuppressed()).containsExactly(redisDown));
	}

	private static DataIntegrityViolationException integrityFailure(String constraint) {
		return new DataIntegrityViolationException("could not save the ballot",
				new ConstraintViolationException("violates " + constraint, new SQLException(), constraint));
	}

	private static Clock clockReading(AtomicReference<Instant> time) {
		return new Clock() {
			@Override
			public ZoneId getZone() {
				return ZoneOffset.UTC;
			}

			@Override
			public Clock withZone(ZoneId zone) {
				return this;
			}

			@Override
			public Instant instant() {
				return time.get();
			}
		};
	}
}
