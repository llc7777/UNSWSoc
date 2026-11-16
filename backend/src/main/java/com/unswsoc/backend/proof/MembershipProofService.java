package com.unswsoc.backend.proof;

import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.net.URI;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.web.server.ResponseStatusException;

@Service
@EnableConfigurationProperties(MembershipProofProperties.class)
public class MembershipProofService {
    private final MembershipProofProperties config;
    private final RedisMembershipProofStore store;
    private final CredWorksMembershipProofClient provider;
    private final MembershipRepository memberships;
    private final AccessPolicy access;
    private final SocietyRepository societies;
    private final UserRepository users;
    private final CredentialCheckLog checkLog;
    private final Clock clock;

    public MembershipProofService(MembershipProofProperties config, RedisMembershipProofStore store,
            CredWorksMembershipProofClient provider, MembershipRepository memberships, AccessPolicy access,
            SocietyRepository societies, UserRepository users, CredentialCheckLog checkLog, Clock clock) {
        this.config = config;
        this.store = store;
        this.provider = provider;
        this.memberships = memberships;
        this.access = access;
        this.societies = societies;
        this.users = users;
        this.checkLog = checkLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public MembershipProofRequest start(UUID owner, UUID society) {
        authorize(owner, society);
        if (!config.configured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership proof is not configured");
        }
        Instant now = clock.instant();
        var allocation = store.start(owner, society, config.fingerprint(), now);
        if (allocation.existing() != null) {
            var existing = allocation.existing();
            return new MembershipProofRequest(existing.requestId(), existing.walletUri(), existing.requestedClaims(),
                    existing.expiresAt(), config.simulated());
        }
        String id = UUID.randomUUID().toString();
        try {
            var created = config.simulated()
                    ? new CredWorksMembershipProofClient.Created("", "", URI.create("urn:unswsoc:simulated-proof:" + id),
                            now.plusSeconds(120)) : provider.start(id, now);
            store.publish(owner, society, allocation.fence(), id, created.uri(), now, created.expiresAt(),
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

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MembershipProofResult result(UUID owner, UUID society, String request) {
        authorize(owner, society);
        var claim = store.claim(owner, society, request, config.fingerprint(), clock.instant());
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
                decision = currentMembership(decision.membership(), decision.society(), owner, society);
                if (decision.status() == MembershipProofResult.Status.VERIFIED) {
                    deadline = config.simulated() ? BigDecimal.valueOf(claim.expiresAt().getEpochSecond()) : evidence.deadline();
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
                || result.status() == MembershipProofResult.Status.REFUSED
                || result.status() == MembershipProofResult.Status.EXPIRED;
        if (!store.release(owner, society, request, claim.fence(), clock.instant(), terminal)) {
            return response(request, clock.instant().isBefore(claim.expiresAt())
                    ? MembershipProofResult.Status.UNAVAILABLE : MembershipProofResult.Status.EXPIRED, "CHECK_EXPIRED");
        }
        Instant finished = clock.instant();
        BigDecimal finishedAt = BigDecimal.valueOf(finished.getEpochSecond()).add(BigDecimal.valueOf(finished.getNano(), 9));
        if (result.status() == MembershipProofResult.Status.VERIFIED && (deadline == null || deadline.compareTo(finishedAt) <= 0)) {
            result = response(request, MembershipProofResult.Status.REFUSED, "EVIDENCE_STALE");
        }
        recordCheck(owner, society, result);
        return result;
    }

    /**
     * One log entry per finished check. Only the poll that released the request reaches this, so overlapping polls
     * cannot log it twice. Pending, unavailable and expired answers are not a verdict on a credential, so they are
     * not logged.
     */
    private void recordCheck(UUID owner, UUID society, MembershipProofResult result) {
        if (result.status() == MembershipProofResult.Status.VERIFIED) {
            checkLog.record(CredentialCheckAction.MEMBERSHIP_ELIGIBILITY, CredentialCheckResult.PASSED,
                    CredentialCheckLog.VERIFIED, owner, society, null);
        } else if (result.status() == MembershipProofResult.Status.REFUSED) {
            checkLog.record(CredentialCheckAction.MEMBERSHIP_ELIGIBILITY, CredentialCheckResult.REFUSED,
                    result.reasonCode(), owner, society, null);
        }
    }

    @Transactional(readOnly = true, isolation = Isolation.READ_COMMITTED)
    public MembershipProofResult simulate(UUID owner, UUID society, String request, UUID membership, Outcome outcome) {
        authorize(owner, society);
        if (!config.simulated()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulated membership proof is disabled");
        }
        UUID reference = memberships.findById(membership).map(Membership::getEffectiveCredentialReference).orElse(membership);
        store.answer(owner, society, request, config.fingerprint(), clock.instant(), outcome.name(), reference);
        return result(owner, society, request);
    }

    private CredWorksMembershipProofClient.Decision simulated(RedisMembershipProofStore.Claim claim, UUID society) {
        if (claim.outcome().isEmpty()) {
            return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.PENDING, null, null, null);
        }
        return switch (Outcome.valueOf(claim.outcome())) {
            case VALID -> new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null,
                    UUID.fromString(claim.membership()), society);
            case SERVICE_UNAVAILABLE -> CredWorksMembershipProofClient.unavailable();
            case EXPIRED -> CredWorksMembershipProofClient.refused("FRESHNESS_CHECK_FAILED");
            case REVOKED -> CredWorksMembershipProofClient.refused("STATUS_CHECK_FAILED");
            case WRONG_SOCIETY -> CredWorksMembershipProofClient.refused("SOCIETY_MISMATCH");
            case INVALID -> CredWorksMembershipProofClient.refused("RESULT_INVALID");
        };
    }

    private CredWorksMembershipProofClient.Decision currentMembership(UUID id, UUID claimedSociety, UUID owner, UUID society) {
        if (!society.equals(claimedSociety)) {
            return CredWorksMembershipProofClient.refused("SOCIETY_MISMATCH");
        }
        var member = memberships.findProofSnapshot(id, owner, RoleName.EXECUTIVE).orElse(null);
        Instant now = clock.instant();
        if (member == null || !society.equals(member.societyId())) {
            return CredWorksMembershipProofClient.refused("SOCIETY_MISMATCH");
        }
        if (member.societyStatus() != SocietyStatus.APPROVED || member.holderStatus() != UserStatus.ACTIVE
                || member.requesterStatus() != UserStatus.ACTIVE || member.executiveAssignment() == null
                || member.membershipStatus() != MembershipStatus.ACTIVE || member.joinedAt().isAfter(now)
                || member.expiresAt() != null && !member.expiresAt().isAfter(now)) {
            return CredWorksMembershipProofClient.refused("MEMBERSHIP_NOT_CURRENT");
        }
        Instant expires = member.expiresAt();
        BigDecimal deadline = expires == null ? null : BigDecimal.valueOf(expires.getEpochSecond())
                .add(BigDecimal.valueOf(expires.getNano(), 9));
        return new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null, id, society, deadline);
    }

    private MembershipProofResult response(String request, MembershipProofResult.Status status, String reason) {
        return new MembershipProofResult(request, status, reason, config.simulated(),
                status == MembershipProofResult.Status.VERIFIED ? clock.instant() : null);
    }

    private void authorize(UUID owner, UUID society) {
        if (!access.isExecutiveOf(owner, society)
                || users.findById(owner).map(user -> user.getStatus() != UserStatus.ACTIVE).orElse(true)
                || societies.findById(society).map(value -> value.getStatus() != SocietyStatus.APPROVED).orElse(true)) {
            throw new AccessDeniedException("Only current executives of an approved society can verify membership");
        }
    }

    public enum Outcome { VALID, EXPIRED, REVOKED, INVALID, WRONG_SOCIETY, SERVICE_UNAVAILABLE }
}
