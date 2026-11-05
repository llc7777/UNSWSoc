package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import com.unswsoc.backend.dto.VoteResultsResponse;
import com.unswsoc.backend.dto.VoteResultsResponse.OptionResult;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.exception.VoteResultsNotReadyException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import com.unswsoc.backend.repository.VoteTallyRepository;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Vote results (H18CBANANA-28). The society's executives and current members see them once the vote
 * has closed, with turnout. Only totals are returned, never who chose what.
 */
@Service
public class VoteResultsService {

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteTallyRepository tallies;
	private final MembershipRepository memberships;
	private final RoleAssignmentRepository roles;
	private final VoteParticipationRepository participations;
	private final Clock clock;

	public VoteResultsService(VoteRepository votes, VoteOptionRepository options, VoteTallyRepository tallies,
			MembershipRepository memberships, RoleAssignmentRepository roles,
			VoteParticipationRepository participations, Clock clock) {
		this.votes = votes;
		this.options = options;
		this.tallies = tallies;
		this.memberships = memberships;
		this.roles = roles;
		this.participations = participations;
		this.clock = clock;
	}

	@Transactional
	public VoteResultsResponse results(UUID userId, UUID societyId, UUID voteId) {
		Instant now = clock.instant();
		// A draft or cancelled vote has no results, and another society's vote is not found here
		Vote vote = votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.filter(found -> found.getStatus() == VoteStatus.OPEN || found.getStatus() == VoteStatus.CLOSED)
				.orElseThrow(() -> new VoteNotFoundException(voteId));
		boolean closed = vote.getStatus() == VoteStatus.CLOSED || !now.isBefore(vote.getClosesAt());

		boolean executive = roles.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId);
		if (!executive && !isCurrentMember(userId, societyId, now)) {
			throw new NotSocietyMemberException();
		}
		// No partial results while the vote is open, for executives too
		if (!closed) {
			throw new VoteResultsNotReadyException(voteId);
		}

		Map<UUID, Long> counts = tallies.countByOption(voteId).stream()
				.collect(Collectors.toMap(VoteTallyRepository.OptionCount::getOptionId,
						VoteTallyRepository.OptionCount::getVotes));
		List<OptionResult> results = options.findAllByVoteIdOrderByPositionAsc(voteId).stream()
				.map(option -> new OptionResult(option.getId(), option.getLabel(), option.getPosition(),
						counts.getOrDefault(option.getId(), 0L)))
				.toList();
		long total = results.stream().mapToLong(OptionResult::votes).sum();
		Vote counted = withEligibleCount(vote, now);
		if (counted.isEligibleCountUnknown()) {
			return new VoteResultsResponse(counted.getId(), counted.getTitle(), counted.getClosesAt(), closed, total,
					null, null, null, results);
		}
		long eligible = counted.getEligibleVoters();
		double turnout = eligible == 0 ? 0 : (double) total / eligible;
		return new VoteResultsResponse(counted.getId(), counted.getTitle(), counted.getClosesAt(), closed, total,
				eligible, turnout, counted.getEligibleCountedAt(), results);
	}

	/**
	 * The vote with its eligible count, saving one on the first read after closing if the job hasn't yet. The save
	 * is write-once in the database, so whichever reader or job run gets there first is the count everyone sees.
	 */
	private Vote withEligibleCount(Vote vote, Instant now) {
		if (vote.isEligibleCountUnknown() || vote.getEligibleVoters() != null) {
			return vote;
		}
		recordEligibleCount(vote, now);
		Vote counted = votes.findById(vote.getId()).orElseThrow();
		boolean stillClosed = counted.getStatus() == VoteStatus.CLOSED
				|| counted.getStatus() == VoteStatus.OPEN && !now.isBefore(counted.getClosesAt());
		if (!stillClosed || counted.getEligibleVoters() == null && !counted.isEligibleCountUnknown()) {
			throw new VoteResultsNotReadyException(vote.getId());
		}
		return counted;
	}

	private int recordEligibleCount(Vote vote, Instant now) {
		// Capture the window before counting, since an executive can edit it during the membership reads.
		UUID id = vote.getId();
		VoteStatus status = vote.getStatus();
		Instant closesAt = vote.getClosesAt();
		Instant cutoff = vote.getEligibilityCutoff();
		return votes.recordEligibleCount(id, countEligible(vote, now), now, status, closesAt, cutoff);
	}

	private boolean isCurrentMember(UUID userId, UUID societyId, Instant now) {
		return memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(membership -> membership.isCurrentAt(now))
				.isPresent();
	}

	/**
	 * Who could vote, by the same rule as casting: a current member when the vote closed who joined by the
	 * cut-off. Everyone who voted counts too, so a membership ending after its ballot can't push turnout over 100%.
	 */
	private int countEligible(Vote vote, Instant now) {
		Instant closedAt = now.isBefore(vote.getClosesAt()) ? now : vote.getClosesAt();
		Set<UUID> eligible = memberships.findAllBySocietyId(vote.getSociety().getId()).stream()
				.filter(membership -> membership.isCurrentAt(closedAt)
						&& !membership.getJoinedAt().isAfter(vote.getEligibilityCutoff()))
				.map(membership -> membership.getUser().getId())
				.collect(Collectors.toCollection(HashSet::new));
		participations.findAllByVoteId(vote.getId())
				.forEach(participation -> eligible.add(participation.getUser().getId()));
		return eligible.size();
	}

	/** Saves the eligible count for votes that closed since the last run, before memberships can change. */
	@Scheduled(initialDelayString = "PT1M", fixedDelayString = "PT1M")
	@Transactional
	public int recordClosedVotes() {
		Instant now = clock.instant();
		List<Vote> closed = votes.findClosedWithoutEligibleCount(VoteStatus.OPEN, VoteStatus.CLOSED, now);
		return closed.stream().mapToInt(vote -> recordEligibleCount(vote, now)).sum();
	}
}
