package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.dto.MyBallotResponse;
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
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Casting a ballot in a society vote (H18CBANANA-27). */
@Service
public class BallotService {

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteBallotRepository ballots;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final Clock clock;

	public BallotService(VoteRepository votes, VoteOptionRepository options, VoteBallotRepository ballots,
			MembershipRepository memberships, UserRepository users, Clock clock) {
		this.votes = votes;
		this.options = options;
		this.ballots = ballots;
		this.memberships = memberships;
		this.users = users;
		this.clock = clock;
	}

	@Transactional
	public MyBallotResponse cast(UUID userId, UUID societyId, UUID voteId, UUID optionId) {
		Instant now = clock.instant();
		// Locks the vote row, so an executive's edit and the first ballot can't both go through
		Vote vote = votes.findByIdAndSocietyId(voteId, societyId)
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		Membership membership = memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(found -> VoteService.isCurrent(found, now))
				.orElseThrow(NotSocietyMemberException::new);
		if (!isOpen(vote, now)) {
			throw new VoteNotOpenException(voteId);
		}
		// joinedAt is the start of the current term: renewal resets it (see the MR notes)
		if (membership.getJoinedAt().isAfter(vote.getEligibilityCutoff())) {
			throw new NotEligibleToVoteException();
		}
		if (ballots.findByVoteIdAndUserId(voteId, userId).isPresent()) {
			throw new AlreadyVotedException(voteId);
		}
		VoteOption option = options.findById(optionId)
				.filter(found -> found.getVote().getId().equals(voteId))
				.orElseThrow(() -> new InvalidVoteException("That option isn't part of this vote"));

		try {
			VoteBallot ballot = ballots.saveAndFlush(
					new VoteBallot(option, users.getReferenceById(userId), null, now));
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

	private static boolean isOpen(Vote vote, Instant now) {
		return vote.getStatus() == VoteStatus.OPEN
				&& !now.isBefore(vote.getOpensAt())
				&& now.isBefore(vote.getClosesAt());
	}
}
