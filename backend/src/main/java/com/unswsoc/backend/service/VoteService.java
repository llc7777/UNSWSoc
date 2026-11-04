package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.UpdateVoteRequest;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.exception.SocietySuspendedException;
import com.unswsoc.backend.exception.VoteLockedException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Society votes for AGM elections and motions (H18CBANANA-26). Casting ballots is H18CBANANA-27. */
@Service
public class VoteService {

	static final int MAX_SLUG_LENGTH = 100;
	private static final long SIX_CHAR_MIN = 36L * 36 * 36 * 36 * 36;

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final VoteBallotRepository ballots;
	private final SocietyRepository societies;
	private final RoleAssignmentRepository roleAssignments;
	private final MembershipRepository memberships;
	private final Clock clock;

	public VoteService(VoteRepository votes, VoteOptionRepository options, VoteBallotRepository ballots,
			SocietyRepository societies, RoleAssignmentRepository roleAssignments, MembershipRepository memberships,
			Clock clock) {
		this.votes = votes;
		this.options = options;
		this.ballots = ballots;
		this.societies = societies;
		this.roleAssignments = roleAssignments;
		this.memberships = memberships;
		this.clock = clock;
	}

	@Transactional
	public VoteResponse create(UUID executiveId, UUID societyId, CreateVoteRequest body) {
		Society society = societies.findSharedById(societyId)
				.orElseThrow(() -> new SocietyNotFoundException(societyId));
		requireExecutive(executiveId, societyId);
		requireApproved(society);
		List<String> labels = labels(body.options());
		validate(body.opensAt(), body.closesAt(), body.eligibilityCutoff(), labels);

		Vote vote = votes.save(new Vote(uniqueSlug(society, body.title()), society, body.title().trim(),
				description(body.description()), body.opensAt(), body.closesAt(), body.eligibilityCutoff(),
				VoteStatus.OPEN));
		return VoteResponse.from(vote, saveOptions(vote, labels), 0);
	}

	/** Changes a vote's question, times and options, but only until someone has voted. */
	@Transactional
	public VoteResponse update(UUID executiveId, UUID societyId, UUID voteId, UpdateVoteRequest body) {
		requireExecutive(executiveId, societyId);
		// Society before vote, the same order as casting a ballot
		requireApproved(societies.findSharedById(societyId)
				.orElseThrow(() -> new SocietyNotFoundException(societyId)));
		Vote vote = votes.findByIdAndSocietyId(voteId, societyId).orElseThrow(() -> new VoteNotFoundException(voteId));
		if (ballots.countByVoteId(voteId) > 0) {
			throw new VoteLockedException(voteId);
		}
		List<String> labels = labels(body.options());
		validate(body.opensAt(), body.closesAt(), body.eligibilityCutoff(), labels);

		vote.revise(body.title().trim(), description(body.description()), body.opensAt(), body.closesAt(),
				body.eligibilityCutoff());
		options.deleteAll(options.findAllByVoteIdOrderByPositionAsc(voteId));
		options.flush();
		return VoteResponse.from(vote, saveOptions(vote, labels), 0);
	}

	/** Every vote the society has run, newest first, for its active members and executives. */
	@Transactional(readOnly = true)
	public List<VoteResponse> list(UUID userId, UUID societyId) {
		if (!societies.existsById(societyId)) {
			throw new SocietyNotFoundException(societyId);
		}
		if (!isExecutive(userId, societyId) && !isActiveMember(userId, societyId)) {
			throw new NotSocietyMemberException();
		}
		return votes.findAllBySocietyIdOrderByOpensAtDesc(societyId).stream()
				.map(vote -> VoteResponse.from(vote, options.findAllByVoteIdOrderByPositionAsc(vote.getId()),
						ballots.countByVoteId(vote.getId())))
				.toList();
	}

	// A suspended society's votes are paused: no new votes and no edits until an admin reactivates it
	private static void requireApproved(Society society) {
		if (society.getStatus() != SocietyStatus.APPROVED) {
			throw new SocietySuspendedException();
		}
	}

	private List<VoteOption> saveOptions(Vote vote, List<String> labels) {
		List<VoteOption> saved = new ArrayList<>();
		for (int i = 0; i < labels.size(); i++) {
			saved.add(options.save(new VoteOption(vote, labels.get(i), i + 1)));
		}
		return saved;
	}

	private static List<String> labels(List<String> options) {
		return options.stream().map(String::trim).toList();
	}

	private static String description(String description) {
		return description == null ? "" : description.trim();
	}

	private void validate(Instant opensAt, Instant closesAt, Instant eligibilityCutoff, List<String> labels) {
		if (!closesAt.isAfter(opensAt)) {
			throw new InvalidVoteException("The vote must close after it opens");
		}
		if (!closesAt.isAfter(clock.instant())) {
			throw new InvalidVoteException("The closing time must be in the future");
		}
		if (eligibilityCutoff.isAfter(opensAt)) {
			throw new InvalidVoteException("The eligibility cut-off must be on or before the opening time");
		}
		Set<String> seen = new HashSet<>();
		for (String label : labels) {
			if (!seen.add(label.toLowerCase(Locale.ROOT))) {
				throw new InvalidVoteException("Options must be different: '" + label + "' appears twice");
			}
		}
	}

	// A random tail keeps two simultaneous creations of the same title from racing for one slug
	private String uniqueSlug(Society society, String title) {
		String titleSlug = SocietyService.slugOf(title);
		String base = society.getSlug() + "-" + (titleSlug.isEmpty() ? "vote" : titleSlug);
		String slug;
		do {
			slug = fit(base, "-" + randomTail());
		} while (votes.existsBySlug(slug));
		return slug;
	}

	private static String randomTail() {
		return Long.toString(ThreadLocalRandom.current().nextLong(SIX_CHAR_MIN, SIX_CHAR_MIN * 36), 36);
	}

	/** Trims the base so base + suffix fits the votes.slug column, whatever the suffix's length. */
	static String fit(String base, String suffix) {
		int room = MAX_SLUG_LENGTH - suffix.length();
		String head = base.length() > room ? base.substring(0, room).replaceAll("-+$", "") : base;
		return head + suffix;
	}

	private boolean isExecutive(UUID userId, UUID societyId) {
		return roleAssignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId);
	}

	private boolean isActiveMember(UUID userId, UUID societyId) {
		Instant now = clock.instant();
		return memberships.findByUserIdAndSocietyId(userId, societyId)
				.filter(membership -> isCurrent(membership, now))
				.isPresent();
	}

	/** Stored ACTIVE isn't enough until the expiry job runs: the term must have started and not yet ended. */
	static boolean isCurrent(Membership membership, Instant now) {
		return membership.statusAt(now) == MembershipStatus.ACTIVE && !membership.getJoinedAt().isAfter(now);
	}

	private void requireExecutive(UUID userId, UUID societyId) {
		if (!isExecutive(userId, societyId)) {
			throw new NotSocietyExecutiveException();
		}
	}
}
