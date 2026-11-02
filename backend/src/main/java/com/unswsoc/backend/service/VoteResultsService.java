package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;

import com.unswsoc.backend.dto.VoteResultsResponse;
import com.unswsoc.backend.dto.VoteResultsResponse.OptionResult;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import com.unswsoc.backend.repository.VoteTallyRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * Vote results (H18CBANANA-28). Executives of the society see live counts; active members see
 * them once the vote has closed. Only totals are returned, never who chose what.
 */
@Service
public class VoteResultsService {

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteTallyRepository tallies;
	private final MembershipRepository memberships;
	private final RoleAssignmentRepository roles;
	private final Clock clock;

	public VoteResultsService(VoteRepository votes, VoteOptionRepository options, VoteTallyRepository tallies,
			MembershipRepository memberships, RoleAssignmentRepository roles, Clock clock) {
		this.votes = votes;
		this.options = options;
		this.tallies = tallies;
		this.memberships = memberships;
		this.roles = roles;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public VoteResultsResponse results(UUID userId, UUID societyId, UUID voteId) {
		Instant now = clock.instant();
		// A draft or cancelled vote has no results, and another society's vote is not found here
		Vote vote = votes.findById(voteId)
				.filter(found -> found.getSociety().getId().equals(societyId))
				.filter(found -> found.getStatus() == VoteStatus.OPEN || found.getStatus() == VoteStatus.CLOSED)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Vote not found"));
		boolean closed = vote.getStatus() == VoteStatus.CLOSED || !now.isBefore(vote.getClosesAt());

		if (!roles.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)) {
			boolean member = memberships.findByUserIdAndSocietyId(userId, societyId)
					.filter(membership -> membership.statusAt(now) == MembershipStatus.ACTIVE)
					.isPresent();
			if (!member) {
				throw new ResponseStatusException(HttpStatus.FORBIDDEN, "Only members of this society can see results");
			}
			if (!closed) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Results are available once the vote closes");
			}
		}

		Map<UUID, Long> counts = tallies.countByOption(voteId).stream()
				.collect(Collectors.toMap(VoteTallyRepository.OptionCount::getOptionId,
						VoteTallyRepository.OptionCount::getVotes));
		List<OptionResult> results = options.findAllByVoteIdOrderByPositionAsc(voteId).stream()
				.map(option -> new OptionResult(option.getId(), option.getLabel(), option.getPosition(),
						counts.getOrDefault(option.getId(), 0L)))
				.toList();
		long total = results.stream().mapToLong(OptionResult::votes).sum();
		return new VoteResultsResponse(vote.getId(), vote.getTitle(), vote.getClosesAt(), closed, total, results);
	}
}
