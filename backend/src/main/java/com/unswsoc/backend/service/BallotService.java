package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.dto.MyBallotResponse;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteParticipation;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.BallotRefusal;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.exception.VotingProofRequiredException;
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
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Casting a ballot in a society vote, backed by a wallet proof of membership (H18CBANANA-27). */
@Service
public class BallotService {

	private static final String ONE_BALLOT_PER_MEMBER = "uk_vote_participation_vote_user";

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteBallotRepository ballots;
	private final VoteParticipationRepository participations;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final CredentialVerificationResultRepository verifications;
	private final VotingProofs proofs;
	private final RoleAssignmentRepository roleAssignments;
	private final SocietyRepository societies;
	private final MembershipHistory history;
	private final Clock clock;

	public BallotService(VoteRepository votes, VoteOptionRepository options, VoteBallotRepository ballots,
			VoteParticipationRepository participations, MembershipRepository memberships, UserRepository users,
			CredentialVerificationResultRepository verifications, VotingProofs proofs,
			RoleAssignmentRepository roleAssignments, SocietyRepository societies, MembershipHistory history,
			Clock clock) {
		this.votes = votes;
		this.options = options;
		this.ballots = ballots;
		this.participations = participations;
		this.memberships = memberships;
		this.users = users;
		this.verifications = verifications;
		this.proofs = proofs;
		this.roleAssignments = roleAssignments;
		this.societies = societies;
		this.history = history;
		this.clock = clock;
	}

	@Transactional
	public MyBallotResponse cast(UUID userId, UUID societyId, UUID voteId, UUID optionId) {
		// Society before vote, the same order as editing a vote, and held until the ballot is saved, so a
		// suspension can't land between this check and the ballot. A proof verified earlier doesn't get past it.
		Society society = societies.findSharedById(societyId).orElseThrow(() -> new VoteNotFoundException(voteId));
		requireApproved(society);
		// Locks the vote row, so an executive's edit and the first ballot can't both go through
		Vote vote = votes.findByIdAndSocietyId(voteId, societyId)
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		// Keep the credential reference stable until the ballot commits, including during a renewal.
		Membership membership = memberships.findLockedByUserIdAndSocietyId(userId, societyId)
				.orElseThrow(() -> new BallotRefusedException(BallotRefusal.NOT_A_MEMBER));
		// Waiting for these locks can carry us past the close or membership expiry.
		Instant now = clock.instant();
		requireEligible(vote, userId, membership, now);
		VoteOption option = options.findById(optionId)
				.filter(found -> found.getVote().getId().equals(voteId))
				.orElseThrow(() -> new InvalidVoteException("That option isn't part of this vote"));
		// Taking the proof means it can't back a second ballot
		CredentialVerificationResult proof = proofs.consume(userId, voteId, membership.getEffectiveCredentialReference())
				.flatMap(verifications::findById)
				.orElseThrow(() -> new VotingProofRequiredException(voteId));

		try {
			participations.saveAndFlush(new VoteParticipation(vote, users.getReferenceById(userId), proof));
			ballots.saveAndFlush(new VoteBallot(option));
			return new MyBallotResponse(voteId, true, null);
		} catch (RuntimeException failure) {
			// Only the (vote, user) key means a second ballot slipped past the check above
			if (failure instanceof DataIntegrityViolationException integrity && isDuplicateBallot(integrity)) {
				throw new BallotRefusedException(BallotRefusal.ALREADY_VOTED);
			}
			// The ballot wasn't saved, so give the proof back: the voter can confirm again without the wallet
			try {
				proofs.record(userId, voteId, proof.getId(), membership.getEffectiveCredentialReference());
			} catch (RuntimeException restoreFailure) {
				// The save failure is the real problem; keep it and attach this one
				failure.addSuppressed(restoreFailure);
			}
			throw failure;
		}
	}

	/** Whether the caller has voted, so the page can show "You've voted" instead of the ballot. */
	@Transactional(readOnly = true)
	public MyBallotResponse mine(UUID userId, UUID societyId, UUID voteId) {
		// Checked before the vote, so a non-member can't probe which votes exist (same rule as VoteService.list)
		if (!isExecutive(userId, societyId) && !isCurrentMember(userId, societyId)) {
			throw new BallotRefusedException(BallotRefusal.NOT_A_MEMBER);
		}
		votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		return participations.findByVoteIdAndUserId(voteId, userId)
				.map(participation -> new MyBallotResponse(voteId, true, null))
				.orElseGet(() -> new MyBallotResponse(voteId, false, null));
	}

	/** The vote, if the user may vote in it right now. Checked before asking for a wallet proof too. */
	@Transactional(readOnly = true)
	public Vote requireEligible(UUID userId, UUID societyId, UUID voteId) {
		Vote vote = votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		requireApproved(vote.getSociety());
		requireEligible(vote, userId, societyId, clock.instant());
		return vote;
	}

	private static void requireApproved(Society society) {
		if (society.getStatus() != SocietyStatus.APPROVED) {
			throw new BallotRefusedException(BallotRefusal.SOCIETY_SUSPENDED);
		}
	}

	private void requireEligible(Vote vote, UUID userId, UUID societyId, Instant now) {
		Membership membership = memberships.findByUserIdAndSocietyId(userId, societyId)
				.orElseThrow(() -> new BallotRefusedException(BallotRefusal.NOT_A_MEMBER));
		requireEligible(vote, userId, membership, now);
	}

	private void requireEligible(Vote vote, UUID userId, Membership membership, Instant now) {
		Optional<BallotRefusal> notCurrent = whyNotCurrent(membership, now);
		if (notCurrent.isPresent()) {
			throw new BallotRefusedException(notCurrent.get());
		}
		if (!isOpen(vote, now)) {
			throw new BallotRefusedException(BallotRefusal.VOTE_NOT_OPEN);
		}
		// Their current run must have started by the cut-off: on-time renewal keeps it, a lapse starts a new one
		if (!history.memberSinceBy(membership, now, vote.getEligibilityCutoff())) {
			throw new BallotRefusedException(BallotRefusal.JOINED_AFTER_CUTOFF);
		}
		if (participations.findByVoteIdAndUserId(vote.getId(), userId).isPresent()) {
			throw new BallotRefusedException(BallotRefusal.ALREADY_VOTED);
		}
	}

	private boolean isExecutive(UUID userId, UUID societyId) {
		return roleAssignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId);
	}

	private boolean isCurrentMember(UUID userId, UUID societyId) {
		Instant now = clock.instant();
		return memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(membership -> membership.isCurrentAt(now))
				.isPresent();
	}

	/**
	 * Why a membership isn't current, if it isn't. Who counts as current comes from Membership.isCurrentAt,
	 * so the vote list, casting and the wallet check can't disagree; only the reason is worked out here.
	 */
	public static Optional<BallotRefusal> whyNotCurrent(Membership membership, Instant now) {
		if (membership.isCurrentAt(now)) {
			return Optional.empty();
		}
		return Optional.of(switch (membership.statusAt(now)) {
			case EXPIRED -> BallotRefusal.MEMBERSHIP_EXPIRED;
			case REVOKED -> BallotRefusal.MEMBERSHIP_REVOKED;
			// Stored as active but not current means the term hasn't started yet
			case ACTIVE -> BallotRefusal.MEMBERSHIP_NOT_STARTED;
		});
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
