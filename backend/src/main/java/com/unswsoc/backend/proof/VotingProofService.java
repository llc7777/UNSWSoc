package com.unswsoc.backend.proof;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;

import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.BallotService;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/**
 * The voter shows their own membership credential before a ballot (H18CBANANA-27). Reuses the
 * membership proof flow from H18CBANANA-20, but the voter owns the check and it is tied to one vote.
 * A verified proof is recorded as a VOTING_ELIGIBILITY verification that backs exactly one ballot.
 */
@Service
public class VotingProofService {

	private final MembershipProofProperties config;
	private final RedisMembershipProofStore store;
	private final CredWorksMembershipProofClient provider;
	private final RedisVotingProofs proofs;
	private final BallotService ballots;
	private final MembershipRepository memberships;
	private final UserRepository users;
	private final CredentialVerificationResultRepository verifications;
	private final Clock clock;

	public VotingProofService(MembershipProofProperties config, RedisMembershipProofStore store,
			CredWorksMembershipProofClient provider, RedisVotingProofs proofs, BallotService ballots,
			MembershipRepository memberships, UserRepository users,
			CredentialVerificationResultRepository verifications, Clock clock) {
		this.config = config;
		this.store = store;
		this.provider = provider;
		this.proofs = proofs;
		this.ballots = ballots;
		this.memberships = memberships;
		this.users = users;
		this.verifications = verifications;
		this.clock = clock;
	}

	@Transactional(readOnly = true)
	public MembershipProofRequest start(UUID voter, UUID society, UUID voteId) {
		// No point asking for a credential from someone who can't vote anyway
		ballots.requireEligible(voter, society, voteId);
		if (!config.configured()) {
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership proof is not configured");
		}
		Instant now = clock.instant();
		// Keyed by voter and vote, so it never shares an allocation with an executive's membership check
		var allocation = store.start(voter, voteId, config.fingerprint(), now);
		if (allocation.existing() != null) {
			var existing = allocation.existing();
			return new MembershipProofRequest(existing.requestId(), existing.walletUri(), existing.requestedClaims(),
					existing.expiresAt(), config.simulated());
		}
		String id = UUID.randomUUID().toString();
		try {
			var created = config.simulated()
					? new CredWorksMembershipProofClient.Created("", "",
							URI.create("urn:unswsoc:simulated-proof:" + id), now.plusSeconds(120))
					: provider.start(id, now);
			store.publish(voter, voteId, allocation.fence(), id, created.uri(), now, created.expiresAt(),
					created.sessionId(), created.capability(), clock.instant());
			return new MembershipProofRequest(id, created.uri(), MembershipProofRequest.CLAIMS,
					created.expiresAt(), config.simulated());
		} catch (ResponseStatusException failure) {
			throw failure;
		} catch (RuntimeException failure) {
			// Do not expose runtime responses, remote session capabilities, or management secrets.
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership verifier is unavailable");
		}
	}

	@Transactional(isolation = Isolation.READ_COMMITTED)
	public MembershipProofResult result(UUID voter, UUID society, UUID voteId, String request) {
		Vote vote = ballots.requireEligible(voter, society, voteId);
		var claim = store.claim(voter, voteId, request, config.fingerprint(), clock.instant());
		if (!"CLAIMED".equals(claim.state())) {
			return switch (claim.state()) {
				case "BUSY" -> response(request, MembershipProofResult.Status.PENDING, null);
				case "EXPIRED" -> response(request, MembershipProofResult.Status.EXPIRED, "SESSION_EXPIRED");
				default -> response(request, MembershipProofResult.Status.UNAVAILABLE, "CONFIGURATION_CHANGED");
			};
		}
		MembershipProofResult result;
		BigDecimal deadline = null;
		try {
			var decision = config.simulated() ? simulated(claim, society)
					: config.configured() ? provider.result(request, claim)
					: CredWorksMembershipProofClient.unavailable();
			if (decision.status() == MembershipProofResult.Status.VERIFIED) {
				var evidence = decision;
				decision = votersMembership(decision.membership(), decision.society(), voter, society, vote);
				if (decision.status() == MembershipProofResult.Status.VERIFIED) {
					deadline = config.simulated() ? BigDecimal.valueOf(claim.expiresAt().getEpochSecond())
							: evidence.deadline();
					if (decision.deadline() != null && deadline != null) {
						deadline = deadline.min(decision.deadline());
					}
					if (deadline == null) {
						decision = CredWorksMembershipProofClient.refused("EVIDENCE_STALE");
					}
				}
			}
			result = response(request, decision.status(), decision.reason());
		} catch (RuntimeException failure) {
			result = response(request, MembershipProofResult.Status.UNAVAILABLE, "PROVIDER_UNAVAILABLE");
		}
		boolean terminal = result.status() == MembershipProofResult.Status.VERIFIED
				|| result.status() == MembershipProofResult.Status.REFUSED;
		if (!store.release(voter, voteId, request, claim.fence(), clock.instant(), terminal)) {
			return response(request, clock.instant().isBefore(claim.expiresAt())
					? MembershipProofResult.Status.UNAVAILABLE : MembershipProofResult.Status.EXPIRED, "CHECK_EXPIRED");
		}
		Instant finished = clock.instant();
		BigDecimal finishedAt = BigDecimal.valueOf(finished.getEpochSecond())
				.add(BigDecimal.valueOf(finished.getNano(), 9));
		if (result.status() == MembershipProofResult.Status.VERIFIED
				&& (deadline == null || deadline.compareTo(finishedAt) <= 0)) {
			return response(request, MembershipProofResult.Status.REFUSED, "EVIDENCE_STALE");
		}
		if (result.status() == MembershipProofResult.Status.VERIFIED) {
			CredentialVerificationResult verified = verifications.save(new CredentialVerificationResult(
					users.getReferenceById(voter), null, VerificationPurpose.VOTING_ELIGIBILITY,
					VerificationStatus.VALID, finished));
			proofs.record(voter, voteId, verified.getId());
		}
		return result;
	}

	/** Test mode only: answers for the voter's own membership, like the simulated wallet. */
	@Transactional(isolation = Isolation.READ_COMMITTED)
	public MembershipProofResult simulate(UUID voter, UUID society, UUID voteId, String request,
			MembershipProofService.Outcome outcome) {
		ballots.requireEligible(voter, society, voteId);
		if (!config.simulated()) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulated membership proof is disabled");
		}
		UUID membership = memberships.findByUserIdAndSocietyId(voter, society)
				.map(Membership::getId)
				.orElseThrow(NotSocietyMemberException::new);
		store.answer(voter, voteId, request, config.fingerprint(), clock.instant(), outcome.name(), membership);
		return result(voter, society, voteId, request);
	}

	private CredWorksMembershipProofClient.Decision simulated(RedisMembershipProofStore.Claim claim, UUID society) {
		if (claim.outcome() == null || claim.outcome().isEmpty()) {
			return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.PENDING, null, null, null);
		}
		return switch (MembershipProofService.Outcome.valueOf(claim.outcome())) {
			case VALID -> new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null,
					UUID.fromString(claim.membership()), society);
			case SERVICE_UNAVAILABLE -> CredWorksMembershipProofClient.unavailable();
			case EXPIRED -> CredWorksMembershipProofClient.refused("FRESHNESS_CHECK_FAILED");
			case REVOKED -> CredWorksMembershipProofClient.refused("STATUS_CHECK_FAILED");
			case WRONG_SOCIETY -> CredWorksMembershipProofClient.refused("SOCIETY_MISMATCH");
			case INVALID -> CredWorksMembershipProofClient.refused("RESULT_INVALID");
		};
	}

	/** The proven membership must be the voter's own, in this society, current, and from before the cut-off. */
	private CredWorksMembershipProofClient.Decision votersMembership(UUID id, UUID claimedSociety, UUID voter,
			UUID society, Vote vote) {
		if (!society.equals(claimedSociety)) {
			return CredWorksMembershipProofClient.refused("SOCIETY_MISMATCH");
		}
		Membership member = id == null ? null : memberships.findById(id).orElse(null);
		if (member == null || !society.equals(member.getSociety().getId())) {
			return CredWorksMembershipProofClient.refused("SOCIETY_MISMATCH");
		}
		if (!voter.equals(member.getUser().getId())) {
			return CredWorksMembershipProofClient.refused("NOT_VOTERS_MEMBERSHIP");
		}
		Instant now = clock.instant();
		if (member.getUser().getStatus() != UserStatus.ACTIVE || member.statusAt(now) != MembershipStatus.ACTIVE
				|| member.getJoinedAt().isAfter(now) || member.getJoinedAt().isAfter(vote.getEligibilityCutoff())) {
			return CredWorksMembershipProofClient.refused("MEMBERSHIP_NOT_CURRENT");
		}
		Instant expires = member.getExpiresAt();
		BigDecimal deadline = expires == null ? null : BigDecimal.valueOf(expires.getEpochSecond())
				.add(BigDecimal.valueOf(expires.getNano(), 9));
		return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null, id, society,
				deadline);
	}

	private MembershipProofResult response(String request, MembershipProofResult.Status status, String reason) {
		return new MembershipProofResult(request, status, reason, config.simulated(),
				status == MembershipProofResult.Status.VERIFIED ? clock.instant() : null);
	}
}
