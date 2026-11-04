package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.dto.MyBallotResponse;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.AlreadyVotedException;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotEligibleToVoteException;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.exception.VoteNotOpenException;
import com.unswsoc.backend.exception.VotingProofRequiredException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Casting a ballot in a society vote, backed by a wallet proof of membership (H18CBANANA-27). */
@Service
public class BallotService {

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteBallotRepository ballots;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final CredentialVerificationResultRepository verifications;
	private final VotingProofs proofs;
	private final Clock clock;

	public BallotService(VoteRepository votes, VoteOptionRepository options, VoteBallotRepository ballots,
			MembershipRepository memberships, UserRepository users,
			CredentialVerificationResultRepository verifications, VotingProofs proofs, Clock clock) {
		this.votes = votes;
		this.options = options;
		this.ballots = ballots;
		this.memberships = memberships;
		this.users = users;
		this.verifications = verifications;
		this.proofs = proofs;
		this.clock = clock;
	}

	@Transactional
	public MyBallotResponse cast(UUID userId, UUID societyId, UUID voteId, UUID optionId) {
		Instant now = clock.instant();
		// Locks the vote row, so an executive's edit and the first ballot can't both go through
		Vote vote = votes.findByIdAndSocietyId(voteId, societyId)
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		requireEligible(vote, userId, societyId, now);
		VoteOption option = options.findById(optionId)
				.filter(found -> found.getVote().getId().equals(voteId))
				.orElseThrow(() -> new InvalidVoteException("That option isn't part of this vote"));
		// Taking the proof means it can't back a second ballot
		CredentialVerificationResult proof = proofs.consume(userId, voteId)
				.flatMap(verifications::findById)
				.orElseThrow(() -> new VotingProofRequiredException(voteId));

		try {
			VoteBallot ballot = ballots.saveAndFlush(
					new VoteBallot(option, users.getReferenceById(userId), proof, now));
			return new MyBallotResponse(voteId, true, ballot.getCastAt());
		} catch (DataIntegrityViolationException duplicate) {
			// The (vote, user) unique key stops a second ballot that slipped past the check above
			throw new AlreadyVotedException(voteId);
		}
	}

	/** Whether the caller has voted, so the page can show "You've voted" instead of the ballot. */
	@Transactional(readOnly = true)
	public MyBallotResponse mine(UUID userId, UUID societyId, UUID voteId) {
		votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		return ballots.findByVoteIdAndUserId(voteId, userId)
				.map(ballot -> new MyBallotResponse(voteId, true, ballot.getCastAt()))
				.orElseGet(() -> new MyBallotResponse(voteId, false, null));
	}

	/** The vote, if the user may vote in it right now. Checked before asking for a wallet proof too. */
	@Transactional(readOnly = true)
	public Vote requireEligible(UUID userId, UUID societyId, UUID voteId) {
		Vote vote = votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		requireEligible(vote, userId, societyId, clock.instant());
		return vote;
	}

	private void requireEligible(Vote vote, UUID userId, UUID societyId, Instant now) {
		Membership membership = memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(found -> VoteService.isCurrent(found, now))
				.orElseThrow(NotSocietyMemberException::new);
		if (!isOpen(vote, now)) {
			throw new VoteNotOpenException(vote.getId());
		}
		// joinedAt is the start of the current term: renewal resets it (see the MR notes)
		if (membership.getJoinedAt().isAfter(vote.getEligibilityCutoff())) {
			throw new NotEligibleToVoteException();
		}
		if (ballots.findByVoteIdAndUserId(vote.getId(), userId).isPresent()) {
			throw new AlreadyVotedException(vote.getId());
		}
	}

	private static boolean isOpen(Vote vote, Instant now) {
		return vote.getStatus() == VoteStatus.OPEN
				&& !now.isBefore(vote.getOpensAt())
				&& now.isBefore(vote.getClosesAt());
	}
}
