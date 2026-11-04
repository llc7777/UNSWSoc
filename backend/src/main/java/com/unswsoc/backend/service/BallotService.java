package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.dto.MyBallotResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteParticipation;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.BallotRefusal;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.hibernate.exception.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Casting a ballot in a society vote (H18CBANANA-27). */
@Service
public class BallotService {

	private static final String ONE_BALLOT_PER_MEMBER = "uk_vote_participation_vote_user";

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteBallotRepository ballots;
	private final VoteParticipationRepository participations;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final RoleAssignmentRepository roleAssignments;
	private final Clock clock;

	public BallotService(VoteRepository votes, VoteOptionRepository options, VoteBallotRepository ballots,
			VoteParticipationRepository participations, MembershipRepository memberships,
			UserRepository users, RoleAssignmentRepository roleAssignments,
			Clock clock) {
		this.votes = votes;
		this.options = options;
		this.ballots = ballots;
		this.participations = participations;
		this.memberships = memberships;
		this.users = users;
		this.roleAssignments = roleAssignments;
		this.clock = clock;
	}

	@Transactional
	public MyBallotResponse cast(UUID userId, UUID societyId, UUID voteId, UUID optionId) {
		// Locks the vote row, so an executive's edit and the first ballot can't both go through
		Vote vote = votes.findByIdAndSocietyId(voteId, societyId)
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		// Read the time only once we hold the lock: waiting for it can carry us past the close
		Instant now = clock.instant();
		Membership membership = memberships.findByUserIdAndSocietyId(userId, societyId)
				.orElseThrow(() -> new BallotRefusedException(BallotRefusal.NOT_A_MEMBER));
		requireCurrent(membership, now);
		if (!isOpen(vote, now)) {
			throw new BallotRefusedException(BallotRefusal.VOTE_NOT_OPEN);
		}
		// joinedAt is the start of the current term: renewal resets it (see the MR notes)
		if (membership.getJoinedAt().isAfter(vote.getEligibilityCutoff())) {
			throw new BallotRefusedException(BallotRefusal.JOINED_AFTER_CUTOFF);
		}
		if (participations.findByVoteIdAndUserId(voteId, userId).isPresent()) {
			throw new BallotRefusedException(BallotRefusal.ALREADY_VOTED);
		}
		VoteOption option = options.findById(optionId)
				.filter(found -> found.getVote().getId().equals(voteId))
				.orElseThrow(() -> new InvalidVoteException("That option isn't part of this vote"));

		try {
			VoteParticipation participation = participations.saveAndFlush(
					new VoteParticipation(vote, users.getReferenceById(userId), null, now));
			ballots.saveAndFlush(new VoteBallot(option));
			return new MyBallotResponse(voteId, true, participation.getCastAt());
		} catch (DataIntegrityViolationException failure) {
			// Only the (vote, user) key means a second ballot slipped past the check above
			if (!isDuplicateBallot(failure)) {
				throw failure;
			}
			throw new BallotRefusedException(BallotRefusal.ALREADY_VOTED);
		}
	}

	/** Whether the caller has voted, so the page can show "You've voted" instead of the ballot. */
	@Transactional(readOnly = true)
	public MyBallotResponse mine(UUID userId, UUID societyId, UUID voteId) {
		// Checked before the vote, so a non-member can't probe which votes exist (same rule as VoteService.list)
		if (!isExecutive(userId, societyId) && !isCurrentMember(userId, societyId)) {
			throw new NotSocietyMemberException();
		}
		votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		return participations.findByVoteIdAndUserId(voteId, userId)
				.map(participation -> new MyBallotResponse(voteId, true, participation.getCastAt()))
				.orElseGet(() -> new MyBallotResponse(voteId, false, null));
	}

	private boolean isExecutive(UUID userId, UUID societyId) {
		return roleAssignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId);
	}

	private boolean isCurrentMember(UUID userId, UUID societyId) {
		Instant now = clock.instant();
		return memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(membership -> VoteService.isCurrent(membership, now))
				.isPresent();
	}

	/** The same rule as VoteService.isCurrent, but it says which part failed. */
	private static void requireCurrent(Membership membership, Instant now) {
		BallotRefusal refusal = switch (membership.statusAt(now)) {
			case EXPIRED -> BallotRefusal.MEMBERSHIP_EXPIRED;
			case REVOKED -> BallotRefusal.MEMBERSHIP_REVOKED;
			case ACTIVE -> membership.getJoinedAt().isAfter(now) ? BallotRefusal.MEMBERSHIP_NOT_STARTED : null;
		};
		if (refusal != null) {
			throw new BallotRefusedException(refusal);
		}
	}

	private static boolean isDuplicateBallot(DataIntegrityViolationException failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
			if (cause instanceof ConstraintViolationException violation) {
				return ONE_BALLOT_PER_MEMBER.equalsIgnoreCase(violation.getConstraintName());
			}
		}
		return false;
	}

	private static boolean isOpen(Vote vote, Instant now) {
		return vote.getStatus() == VoteStatus.OPEN
				&& !now.isBefore(vote.getOpensAt())
				&& now.isBefore(vote.getClosesAt());
	}
}
