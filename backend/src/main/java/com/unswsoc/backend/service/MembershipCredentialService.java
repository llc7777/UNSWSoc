package com.unswsoc.backend.service;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import com.unswsoc.backend.config.AuthenticatedWallet;
import com.unswsoc.backend.entity.MembershipIssuanceAttempt;
import com.unswsoc.backend.entity.MembershipIssuanceJob;
import com.unswsoc.backend.repository.MembershipIssuanceAttemptRepository;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import com.unswsoc.backend.vc.MembershipCredentialIssuer;
import com.unswsoc.backend.vc.MembershipIssuanceRequest;
import com.unswsoc.backend.vc.MembershipIssuanceResult;
import com.unswsoc.backend.vc.MembershipIssuanceStatus;
import com.unswsoc.backend.vc.SimulatedMembershipCredentialIssuer;
import com.unswsoc.backend.vc.UnavailableMembershipCredentialIssuer;
import com.unswsoc.backend.vc.VcPlatformException;
import jakarta.persistence.EntityManager;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

/** Dispatch is separate from approval. Only a committed sending marker permits a provider POST. */
@Service
public class MembershipCredentialService {
	public record Status(UUID jobId, String societyName, String state, String eligibility,
			boolean simulated, boolean canStart, Instant offerExpiresAt, String walletUri) {
		@Override
		public String toString() {
			return "MembershipCredentialStatus[state=" + state + "]";
		}
	}

	private final MembershipIssuanceJobRepository jobs;
	private final MembershipIssuanceAttemptRepository attempts;
	private final MembershipIssuanceEligibilityService eligibility;
	private final MembershipCredentialIssuer issuer;
	private final EntityManager entities;
	private final TransactionTemplate tx;
	private final Clock clock;
	private final String configuration;
	private final boolean simulated;

	public MembershipCredentialService(MembershipIssuanceJobRepository jobs,
			MembershipIssuanceAttemptRepository attempts, MembershipIssuanceEligibilityService eligibility,
			MembershipCredentialIssuer issuer, EntityManager entities, PlatformTransactionManager transactions,
			Clock clock, @Value("${unswsoc.membership-issuance.configuration-id:}") String configuration) {
		this.jobs = jobs;
		this.attempts = attempts;
		this.eligibility = eligibility;
		this.issuer = issuer;
		this.entities = entities;
		this.tx = new TransactionTemplate(transactions);
		this.tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
		this.clock = clock;
		this.simulated = issuer instanceof SimulatedMembershipCredentialIssuer;
		this.configuration = simulated ? "unswsoc_membership_simulated" : configuration;
	}

	public List<Status> list(UUID owner, AuthenticatedWallet wallet) {
		return tx.execute(ignored -> jobs.findAllByMembershipUserIdOrderByQueuedAtDesc(owner).stream()
				.map(job -> view(job, latest(job.getId()), wallet, false)).toList());
	}

	public Status start(UUID owner, UUID jobId, AuthenticatedWallet wallet) {
		UUID sendId = tx.execute(ignored -> {
			MembershipIssuanceJob job = owned(owner, jobId);
			MembershipIssuanceAttempt previous = latest(jobId);
			if (previous != null && !"EXPIRED".equals(previous.getState())) {
				return null;
			}
			if (!bound(owner, wallet)) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Sign in again with the receiving wallet");
			}
			if (!available()) {
				throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership issuer is not configured");
			}
			requireEligible(jobId);
			Instant now = clock.instant().truncatedTo(ChronoUnit.SECONDS);
			Instant until = job.getValidUntil().truncatedTo(ChronoUnit.SECONDS);
			Instant deadline = now.plusSeconds(600).isBefore(until) ? now.plusSeconds(600) : until;
			if (!deadline.isAfter(now)) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Membership has expired");
			}
			MembershipIssuanceRequest request = new MembershipIssuanceRequest(UUID.randomUUID(),
					job.getMembership().getEffectiveCredentialReference(), job.getMembership().getSociety().getId(), configuration,
					wallet.thumbprint(), job.getValidFrom().truncatedTo(ChronoUnit.SECONDS), until, deadline);
			return attempts.saveAndFlush(new MembershipIssuanceAttempt(jobId,
					previous == null ? 1 : previous.getAttemptNumber() + 1, request, simulated, now,
					job.getMembership().getJoinedAt(), job.getMembership().getExpiresAt())).getId();
		});
		if (sendId != null) {
			// This transaction starts only after the sending marker above has committed.
			tx.executeWithoutResult(ignored -> dispatch(owner, jobId, sendId));
		}
		return status(owner, jobId, wallet, false);
	}

	public Status status(UUID owner, UUID jobId, AuthenticatedWallet wallet, boolean refresh) {
		return tx.execute(ignored -> {
			MembershipIssuanceJob job = owned(owner, jobId);
			MembershipIssuanceAttempt attempt = latest(jobId);
			if (attempt != null && "SENDING".equals(attempt.getState())
					&& !clock.instant().isBefore(attempt.getStartedAt().plusSeconds(60))) {
				attempt.uncertain();
			}
			if (refresh && attempt != null && "OFFERED".equals(attempt.getState())) {
				if (attempt.isSimulated() != simulated) {
					throw new ResponseStatusException(HttpStatus.CONFLICT, "Issuer mode changed; contact the team");
				}
				try {
					Instant readStartedAt = clock.instant();
					MembershipIssuanceResult result = issuer.fetchIssuanceStatus(attempt.getIssuanceId());
					if (result.simulated() != attempt.isSimulated()) {
						attempt.uncertain();
					} else if (result.status() == MembershipIssuanceStatus.PENDING
							// CredWorks tokens redeemed just before offer expiry remain live for 300 seconds.
							&& !readStartedAt.isBefore(attempt.getOfferExpiresAt().plusSeconds(simulated ? 0 : 300))) {
						attempt.apply(new MembershipIssuanceResult(MembershipIssuanceStatus.EXPIRED,
								null, "OFFER_EXPIRED", simulated), clock.instant());
					} else {
						attempt.apply(result, clock.instant());
					}
				} catch (VcPlatformException e) {
					// A read can be repeated safely. Keep the last confirmed state during an outage.
					throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership status unavailable");
				}
			}
			return view(job, attempt, wallet, true);
		});
	}

	public Status simulateReceipt(UUID owner, UUID jobId, AuthenticatedWallet wallet) {
		if (!(issuer instanceof SimulatedMembershipCredentialIssuer simulator)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		tx.executeWithoutResult(ignored -> {
			owned(owner, jobId);
			requireEligible(jobId);
			MembershipIssuanceAttempt attempt = latest(jobId);
			if (attempt == null || !attempt.isSimulated() || !"OFFERED".equals(attempt.getState())) {
				throw new ResponseStatusException(HttpStatus.CONFLICT);
			}
			try {
				simulator.completeIssuance(attempt.getIssuanceId(), true);
			} catch (java.util.NoSuchElementException | IllegalStateException e) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "Check the simulated offer status first");
			}
		});
		return status(owner, jobId, wallet, true);
	}

	private void dispatch(UUID owner, UUID jobId, UUID attemptId) {
		MembershipIssuanceJob job = owned(owner, jobId);
		MembershipIssuanceAttempt attempt = attempts.findById(attemptId).orElseThrow();
		if (!"SENDING".equals(attempt.getState())) {
			return;
		}
		// These row locks also fence ordinary SQL updates by account, society and membership services.
		entities.createNativeQuery("select m.id from memberships m join users u on u.id = m.user_id "
				+ "join societies s on s.id = m.society_id where m.id = :id for update of u, s, m")
				.setParameter("id", job.getMembership().getId()).getSingleResult();
		entities.refresh(job.getMembership());
		if (eligibility.check(jobId) != MembershipIssuanceEligibility.ELIGIBLE
				|| !attempt.getCredentialReference().equals(job.getMembership().getEffectiveCredentialReference())
				|| !attempt.getSourceJoinedAt().equals(job.getMembership().getJoinedAt())
				|| !attempt.getSourceExpiresAt().equals(job.getMembership().getExpiresAt())) {
			attempt.cancelled();
			return;
		}
		try {
			MembershipIssuanceRequest request = new MembershipIssuanceRequest(attempt.getId(),
					attempt.getCredentialReference(), job.getMembership().getSociety().getId(), attempt.getConfigurationId(),
					attempt.getRecipientThumbprint(), attempt.getValidFrom(),
					attempt.getValidUntil(), attempt.getOfferExpiresAt());
			var offer = issuer.startIssuance(request);
			if (offer.simulated() != simulated || offer.expiresAt().isAfter(attempt.getOfferExpiresAt())) {
				attempt.uncertain();
			} else {
				attempt.offered(offer);
			}
		} catch (VcPlatformException | IllegalArgumentException e) {
			attempt.uncertain();
		}
	}

	private MembershipIssuanceJob owned(UUID owner, UUID id) {
		MembershipIssuanceJob job = jobs.findLockedById(id)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND));
		if (!job.getMembership().getUser().getId().equals(owner)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		return job;
	}

	private MembershipIssuanceAttempt latest(UUID id) {
		return attempts.findFirstByJobIdOrderByAttemptNumberDesc(id).orElse(null);
	}

	private void requireEligible(UUID id) {
		if (eligibility.check(id) != MembershipIssuanceEligibility.ELIGIBLE) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "Membership is no longer eligible");
		}
	}

	private boolean available() {
		return !(issuer instanceof UnavailableMembershipCredentialIssuer) && !configuration.isBlank();
	}

	private boolean bound(UUID owner, AuthenticatedWallet wallet) {
		return wallet != null && wallet.userId().equals(owner) && wallet.simulated() == simulated;
	}

	private Status view(MembershipIssuanceJob job, MembershipIssuanceAttempt attempt,
			AuthenticatedWallet wallet, boolean handoff) {
		String eligible = eligibility.check(job.getId()).name();
		boolean active = "ELIGIBLE".equals(eligible);
		boolean sessionBound = bound(job.getMembership().getUser().getId(), wallet);
		boolean receivingWallet = sessionBound && (attempt == null || (attempt.isSimulated() == simulated
				&& wallet.thumbprint().equals(attempt.getRecipientThumbprint())));
		boolean offered = attempt != null && "OFFERED".equals(attempt.getState()) && active && receivingWallet
				&& clock.instant().isBefore(attempt.getOfferExpiresAt());
		return new Status(job.getId(), job.getMembership().getSociety().getName(),
				attempt == null ? "WAITING_FOR_HOLDER" : attempt.getState(), eligible,
				attempt == null ? simulated : attempt.isSimulated(),
				active && available() && sessionBound && (attempt == null || "EXPIRED".equals(attempt.getState())),
				attempt == null ? null : attempt.getOfferExpiresAt(), handoff && offered ? attempt.getWalletUri() : null);
	}
}
