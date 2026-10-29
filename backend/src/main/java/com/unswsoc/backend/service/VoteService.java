package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Society votes for AGM elections and motions (H18CBANANA-26). Casting ballots is H18CBANANA-27. */
@Service
public class VoteService {

	private final VoteRepository votes;
	private final VoteOptionRepository options;
	private final SocietyRepository societies;
	private final RoleAssignmentRepository roleAssignments;
	private final Clock clock;

	public VoteService(VoteRepository votes, VoteOptionRepository options, SocietyRepository societies,
			RoleAssignmentRepository roleAssignments, Clock clock) {
		this.votes = votes;
		this.options = options;
		this.societies = societies;
		this.roleAssignments = roleAssignments;
		this.clock = clock;
	}

	@Transactional
	public VoteResponse create(UUID executiveId, UUID societyId, CreateVoteRequest body) {
		Society society = societies.findById(societyId).orElseThrow(() -> new SocietyNotFoundException(societyId));
		requireExecutive(executiveId, societyId);
		List<String> labels = body.options().stream().map(String::trim).toList();
		validate(body, labels);

		String description = body.description() == null ? "" : body.description().trim();
		Vote vote = votes.save(new Vote(uniqueSlug(society, body.title()), society, body.title().trim(), description,
				body.opensAt(), body.closesAt(), body.eligibilityCutoff(), VoteStatus.OPEN));
		List<VoteOption> saved = new ArrayList<>();
		for (int i = 0; i < labels.size(); i++) {
			saved.add(options.save(new VoteOption(vote, labels.get(i), i + 1)));
		}
		return VoteResponse.from(vote, saved);
	}

	/** Every vote the society has run, newest first. */
	@Transactional(readOnly = true)
	public List<VoteResponse> list(UUID societyId) {
		if (!societies.existsById(societyId)) {
			throw new SocietyNotFoundException(societyId);
		}
		return votes.findAllBySocietyIdOrderByOpensAtDesc(societyId).stream()
				.map(vote -> VoteResponse.from(vote, options.findAllByVoteIdOrderByPositionAsc(vote.getId())))
				.toList();
	}

	private void validate(CreateVoteRequest body, List<String> labels) {
		Instant now = clock.instant();
		if (!body.closesAt().isAfter(body.opensAt())) {
			throw new InvalidVoteException("The vote must close after it opens");
		}
		if (!body.closesAt().isAfter(now)) {
			throw new InvalidVoteException("The closing time must be in the future");
		}
		if (body.eligibilityCutoff().isAfter(body.opensAt())) {
			throw new InvalidVoteException("The eligibility cut-off must be on or before the opening time");
		}
		Set<String> seen = new HashSet<>();
		for (String label : labels) {
			if (!seen.add(label.toLowerCase(Locale.ROOT))) {
				throw new InvalidVoteException("Options must be different: '" + label + "' appears twice");
			}
		}
	}

	private String uniqueSlug(Society society, String title) {
		String base = society.getSlug() + "-" + SocietyService.slugOf(title);
		String slug = base;
		for (int n = 2; votes.existsBySlug(slug); n++) {
			slug = base + "-" + n;
		}
		return slug;
	}

	private void requireExecutive(UUID userId, UUID societyId) {
		if (!roleAssignments.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, societyId)) {
			throw new NotSocietyExecutiveException();
		}
	}
}
