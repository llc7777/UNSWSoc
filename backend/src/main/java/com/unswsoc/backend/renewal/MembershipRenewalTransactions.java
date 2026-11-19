package com.unswsoc.backend.renewal;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.service.MembershipHistory;
import com.unswsoc.backend.service.MembershipInitialIssuanceService;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

/** Short local transactions; provider HTTP calls belong to MembershipRenewalService. */
@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class MembershipRenewalTransactions {
    private final MembershipRenewalRepository renewals;
    private final MembershipRepository memberships;
    private final SocietyRepository societies;
    private final UserRepository users;
    private final RoleAssignmentRepository roles;
    private final MembershipRenewalProvider provider;
    private final MembershipInitialIssuanceService initialIssuance;
    private final MembershipHistory history;
    private final Clock clock;

    public MembershipRenewalTransactions(MembershipRenewalRepository renewals, MembershipRepository memberships,
            SocietyRepository societies, UserRepository users, RoleAssignmentRepository roles,
            MembershipRenewalProvider provider, MembershipInitialIssuanceService initialIssuance,
            MembershipHistory history, Clock clock) {
        this.renewals = renewals;
        this.memberships = memberships;
        this.societies = societies;
        this.users = users;
        this.roles = roles;
        this.provider = provider;
        this.initialIssuance = initialIssuance;
        this.history = history;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public RenewalEligibility eligibility(UUID owner, UUID societyId) {
        activeUser(owner, false);
        Society society = approvedSociety(societyId, false);
        Membership member = memberships.findByUserIdAndSocietyId(owner, societyId).orElse(null);
        Instant now = clock.instant();
        MembershipRenewal latest = member == null ? null : latest(member);
        String reason = eligibilityReason(member, society, now);
        if (reason == null && latest != null && latest.getStatus().open()) {
            reason = "RENEWAL_IN_PROGRESS";
        }
        Instant expiry = member == null ? null : member.getExpiresAt();
        Instant opens = expiry == null ? null : expiry.minusSeconds(society.getRenewalWindowDays() * 86_400L);
        return new RenewalEligibility(member == null ? null : member.getId(), societyId, society.getName(), reason == null,
                reason, opens, expiry, Instant.ofEpochSecond(now.getEpochSecond()).plusSeconds(31_536_000),
                society.isRenewalApprovalRequired(), provider.simulated(), latest == null ? null : RenewalResponse.from(latest, true));
    }

    public RenewalResponse request(UUID owner, UUID societyId) {
        Society society = approvedSociety(societyId, true);
        activeUser(owner, true);
        Membership member = ownedMembership(owner, societyId);
        MembershipRenewal latest = latest(member);
        if (latest != null && latest.getStatus().open()) {
            if (!latest.matchesSource(member)) {
                latest.mark(RenewalStatus.FAILED, "MEMBERSHIP_CHANGED");
                renewals.flush();
            } else {
                return RenewalResponse.from(latest, true);
            }
        }
        String reason = eligibilityReason(member, society, clock.instant());
        if (reason != null) {
            throw new ResponseStatusException("PROVIDER_UNAVAILABLE".equals(reason) ? HttpStatus.SERVICE_UNAVAILABLE
                    : HttpStatus.CONFLICT, reason);
        }
        if (!provider.simulated() && member.getCurrentIssuanceId() == null) {
            // The membership lock keeps this trusted receipt bound to the exact current term.
            var confirmed = initialIssuance.find(member).orElseThrow(() ->
                    new ResponseStatusException(HttpStatus.CONFLICT, "INITIAL_CREDENTIAL_NOT_LINKED"));
            member.linkInitialIssuance(confirmed.issuanceId(), confirmed.activatedAt());
        }
        var renewal = new MembershipRenewal(member, micros(clock.instant()), society.isRenewalApprovalRequired(), provider.simulated());
        renewals.saveAndFlush(renewal);
        return RenewalResponse.from(renewal, true);
    }

    @Transactional(readOnly = true)
    public List<RenewalResponse> mine(UUID owner) {
        activeUser(owner, false);
        return renewals.findAllByMembershipUserIdOrderByRequestedAtDesc(owner).stream()
                .map(renewal -> RenewalResponse.from(renewal, true)).toList();
    }

    @Transactional(readOnly = true)
    public List<RenewalResponse> pending(UUID executive, UUID societyId) {
        Society society = approvedSociety(societyId, false);
        requireExecutive(executive, society, false);
        return renewals.findAllByMembershipSocietyIdAndStatusOrderByRequestedAtAsc(societyId, RenewalStatus.PENDING_APPROVAL)
                .stream().map(renewal -> RenewalResponse.from(renewal, false)).toList();
    }

    @Transactional(readOnly = true)
    public RenewalPolicy policy(UUID executive, UUID societyId) {
        Society society = approvedSociety(societyId, false);
        requireExecutive(executive, society, false);
        return RenewalPolicy.from(society);
    }

    public RenewalPolicy policy(UUID executive, UUID societyId, RenewalPolicy policy) {
        Society society = approvedSociety(societyId, true);
        requireExecutive(executive, society, true);
        society.updateRenewalPolicy(policy.enabled(), policy.windowDays(), policy.approvalRequired());
        if (policy.approvalRequired()) {
            for (RenewalStatus status : new RenewalStatus[] {RenewalStatus.APPROVED, RenewalStatus.DISPATCHING,
                    RenewalStatus.OFFERED, RenewalStatus.UNCERTAIN}) {
                renewals.findAllByMembershipSocietyIdAndStatusOrderByRequestedAtAsc(societyId, status).stream()
                        .filter(renewal -> renewal.getReviewedBy() == null).forEach(MembershipRenewal::requireApproval);
            }
        }
        if (!policy.enabled()) {
            renewals.findAllByMembershipSocietyIdAndStatusOrderByRequestedAtAsc(societyId, RenewalStatus.OFFERED)
                    .forEach(renewal -> renewal.mark(RenewalStatus.UNCERTAIN, "RENEWAL_DISABLED"));
        }
        return RenewalPolicy.from(society);
    }

    public RenewalResponse review(UUID executive, UUID societyId, UUID renewalId, String rejection) {
        Society society = approvedSociety(societyId, true);
        User reviewer = requireExecutive(executive, society, true);
        MembershipRenewal renewal = scopedRenewal(societyId, renewalId);
        Membership member = memberships.findLockedById(renewal.getMembership().getId()).orElseThrow();
        if (renewal.getStatus() != RenewalStatus.PENDING_APPROVAL) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Renewal has already been reviewed");
        }
        String problem = sourceProblem(renewal, member, society, false);
        if (problem != null || renewal.getValidFrom() == null && !clock.instant().isBefore(renewal.getSourceExpiresAt())) {
            renewal.mark(problem == null ? RenewalStatus.EXPIRED : RenewalStatus.FAILED,
                    problem == null ? "MEMBERSHIP_EXPIRED" : problem);
        } else if (rejection == null) {
            renewal.approve(reviewer, micros(clock.instant()));
        } else {
            renewal.reject(reviewer, micros(clock.instant()), rejection.trim());
        }
        return RenewalResponse.from(renewal, false);
    }

    public Prepared prepare(UUID owner, UUID societyId, UUID renewalId) {
        Context context = ownedContext(owner, societyId, renewalId);
        MembershipRenewal renewal = context.renewal();
        if (!renewal.getStatus().open()) {
            return prepared(renewal, null);
        }
        String problem = sourceProblem(renewal, context.member(), context.society(), false);
        if (problem != null) {
            renewal.mark(RenewalStatus.FAILED, problem);
            return prepared(renewal, null);
        }
        if (!context.society().isRenewalEnabled()) {
            return unavailable(renewal, "RENEWAL_DISABLED");
        }
        if ((renewal.isApprovalRequired() || context.society().isRenewalApprovalRequired()) && renewal.getReviewedBy() == null) {
            renewal.requireApproval();
            return prepared(renewal, null);
        }
        if (renewal.getStatus() == RenewalStatus.PENDING_APPROVAL) {
            return prepared(renewal, null);
        }
        if (!provider.available()) {
            return unavailable(renewal, "PROVIDER_UNAVAILABLE");
        }
        if (renewal.isSimulated() != provider.simulated() || renewal.getConfigurationFingerprint() != null
                && !renewal.getConfigurationFingerprint().equals(provider.configurationFingerprint())) {
            return unavailable(renewal, "CONFIGURATION_CHANGED");
        }
        if (renewal.getValidFrom() == null) {
            String reason = eligibilityReason(context.member(), context.society(), clock.instant());
            if (reason != null) {
                renewal.mark("MEMBERSHIP_EXPIRED".equals(reason) ? RenewalStatus.EXPIRED : RenewalStatus.FAILED, reason);
                return prepared(renewal, null);
            }
            renewal.prepare(provider.configurationFingerprint(), clock.instant());
            if (!renewal.getValidUntil().isAfter(renewal.getSourceExpiresAt())) {
                renewal.mark(RenewalStatus.FAILED, "TERM_NOT_EXTENDED");
                return prepared(renewal, null);
            }
        }
        renewal.resumeOffer();
        return prepared(renewal, renewal.dispatch());
    }

    public RenewalResponse handoff(UUID owner, UUID societyId, UUID renewalId, MembershipRenewalProvider.Dispatch dispatch,
            MembershipRenewalProvider.Handoff handoff) {
        Context context = ownedContext(owner, societyId, renewalId);
        MembershipRenewal renewal = context.renewal();
        if (!sameDispatch(renewal, dispatch) || !renewal.getStatus().open()) {
            return RenewalResponse.from(renewal, true);
        }
        if (handoff == null || handoff.simulated() != renewal.isSimulated() || handoff.providerRenewalId() == null
                || handoff.providerRenewalId().isBlank() || handoff.providerRenewalId().length() > 200
                || handoff.walletUri() == null || !handoff.walletUri().isAbsolute() || handoff.walletUri().toString().length() > 4096
                || handoff.expiresAt() == null || !handoff.expiresAt().equals(renewal.getOfferExpiresAt())
                || renewal.getProviderRenewalId() != null && !renewal.getProviderRenewalId().equals(handoff.providerRenewalId())) {
            return RenewalResponse.from(renewal, true).unavailable("PROVIDER_RESPONSE_INVALID");
        }
        renewal.offered(handoff);
        String problem = sourceProblem(renewal, context.member(), context.society(), false);
        if (problem != null) {
            renewal.mark(RenewalStatus.FAILED, problem);
            return RenewalResponse.from(renewal, true);
        }
        if (!context.society().isRenewalEnabled()) {
            renewal.mark(RenewalStatus.UNCERTAIN, "RENEWAL_DISABLED");
            return RenewalResponse.from(renewal, true).unavailable("RENEWAL_DISABLED");
        }
        if (context.society().isRenewalApprovalRequired() && renewal.getReviewedBy() == null) {
            renewal.requireApproval();
        }
        return RenewalResponse.from(renewal, true);
    }

    public RenewalResponse unavailable(UUID owner, UUID societyId, UUID renewalId, boolean uncertain, String reason) {
        Context context = ownedContext(owner, societyId, renewalId);
        MembershipRenewal renewal = context.renewal();
        if (renewal.getStatus() == RenewalStatus.DISPATCHING || renewal.getStatus() == RenewalStatus.UNCERTAIN) {
            renewal.mark(uncertain ? RenewalStatus.UNCERTAIN : RenewalStatus.APPROVED, "PROVIDER_UNAVAILABLE");
        }
        return RenewalResponse.from(renewal, true).unavailable(reason);
    }

    public RenewalResponse receipt(UUID owner, UUID societyId, UUID renewalId, MembershipRenewalProvider.Dispatch dispatch,
            String providerRenewalId, MembershipRenewalProvider.Receipt receipt) {
        Context context = ownedContext(owner, societyId, renewalId);
        MembershipRenewal renewal = context.renewal();
        if (renewal.getStatus() == RenewalStatus.ISSUED || !renewal.getStatus().open()) {
            return RenewalResponse.from(renewal, true);
        }
        if (!sameDispatch(renewal, dispatch) || !providerRenewalId.equals(renewal.getProviderRenewalId())
                || !provider.configurationFingerprint().equals(renewal.getConfigurationFingerprint())
                || provider.simulated() != renewal.isSimulated()) {
            return RenewalResponse.from(renewal, true).unavailable("CONFIGURATION_CHANGED");
        }
        String problem = sourceProblem(renewal, context.member(), context.society(), false);
        if (problem != null) {
            renewal.mark(RenewalStatus.FAILED, problem);
            return RenewalResponse.from(renewal, true);
        }
        if (!context.society().isRenewalEnabled()) {
            return RenewalResponse.from(renewal, true).unavailable("RENEWAL_DISABLED");
        }
        if ((renewal.isApprovalRequired() || context.society().isRenewalApprovalRequired()) && renewal.getReviewedBy() == null) {
            renewal.requireApproval();
            return RenewalResponse.from(renewal, true);
        }
        if (receipt == null || receipt.simulated() != renewal.isSimulated() || receipt.status() == null) {
            return RenewalResponse.from(renewal, true).unavailable("PROVIDER_RESPONSE_INVALID");
        }
        switch (receipt.status()) {
            case PENDING -> { }
            case FAILED -> renewal.mark(RenewalStatus.FAILED, "ISSUANCE_FAILED");
            case EXPIRED -> renewal.mark(RenewalStatus.EXPIRED, "OFFER_EXPIRED");
            case COMPLETED -> {
                String issuance = receipt.successorIssuanceId();
                if (!receipt.predecessorRetired() || issuance == null || issuance.isBlank() || issuance.length() > 200
                        || issuance.equals(dispatch.predecessorIssuanceId())
                        || !dispatch.validFrom().isBefore(renewal.getSourceExpiresAt())) {
                    return RenewalResponse.from(renewal, true).unavailable("PROVIDER_RESPONSE_INVALID");
                }
                Instant now = clock.instant();
                if (!now.isBefore(renewal.getValidUntil())) {
                    renewal.mark(RenewalStatus.EXPIRED, "REPLACEMENT_EXPIRED");
                    break;
                }
                Instant activated = micros(now);
                context.member().activateRenewal(renewal.getValidUntil(), renewal.getReplacementReference(), issuance, activated);
                history.renewed(context.member(), activated, dispatch.validFrom());
                renewal.mark(RenewalStatus.ISSUED, null);
                memberships.flush();
            }
        }
        return RenewalResponse.from(renewal, true);
    }

    private Context ownedContext(UUID owner, UUID societyId, UUID renewalId) {
        Society society = approvedSociety(societyId, true);
        activeUser(owner, true);
        Membership member = ownedMembership(owner, societyId);
        MembershipRenewal renewal = renewals.findLockedById(renewalId)
                .filter(value -> value.getMembership().getId().equals(member.getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Renewal not found"));
        return new Context(society, member, renewal);
    }

    private MembershipRenewal scopedRenewal(UUID societyId, UUID renewalId) {
        return renewals.findLockedById(renewalId)
                .filter(value -> value.getMembership().getSociety().getId().equals(societyId))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Renewal not found"));
    }

    private Membership ownedMembership(UUID owner, UUID societyId) {
        return memberships.findLockedByUserIdAndSocietyId(owner, societyId)
                .orElseThrow(() -> new AccessDeniedException("Only the membership owner can request renewal"));
    }

    private Society approvedSociety(UUID societyId, boolean lock) {
        return (lock ? societies.findLockedById(societyId) : societies.findById(societyId))
                .filter(value -> value.getStatus() == SocietyStatus.APPROVED)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Approved society not found"));
    }

    private User activeUser(UUID userId, boolean lock) {
        if (userId == null) {
            throw new AccessDeniedException("An active signed-in account is required");
        }
        return (lock ? users.findLockedById(userId) : users.findById(userId))
                .filter(value -> value.getStatus() == UserStatus.ACTIVE)
                .orElseThrow(() -> new AccessDeniedException("An active signed-in account is required"));
    }

    private User requireExecutive(UUID userId, Society society, boolean lock) {
        User user = activeUser(userId, lock);
        Membership membership = (lock ? memberships.findLockedByUserIdAndSocietyId(userId, society.getId())
                : memberships.findByUserIdAndSocietyId(userId, society.getId())).orElse(null);
        if (!roles.existsByUserIdAndRoleNameAndSocietyId(userId, RoleName.EXECUTIVE, society.getId())
                || membership == null || !current(membership, clock.instant())) {
            throw new AccessDeniedException("Only current executives of this society can review renewals");
        }
        return user;
    }

    private MembershipRenewal latest(Membership member) {
        List<MembershipRenewal> history = renewals.findAllByMembershipIdOrderByRequestedAtDesc(member.getId());
        return history.stream().filter(renewal -> renewal.getStatus().open()).findFirst()
                .orElseGet(() -> history.stream().findFirst().orElse(null));
    }

    private String eligibilityReason(Membership member, Society society, Instant now) {
        if (member == null) {
            return "NOT_A_MEMBER";
        }
        if (!society.isRenewalEnabled()) {
            return "RENEWAL_DISABLED";
        }
        if (member.getExpiresAt() == null) {
            return "NO_EXPIRY";
        }
        if (!now.isBefore(member.getExpiresAt())) {
            return "MEMBERSHIP_EXPIRED";
        }
        if (!current(member, now)) {
            return "MEMBERSHIP_NOT_CURRENT";
        }
        if (now.isBefore(member.getExpiresAt().minusSeconds(society.getRenewalWindowDays() * 86_400L))) {
            return "OUTSIDE_RENEWAL_WINDOW";
        }
        if (!provider.available()) {
            return "PROVIDER_UNAVAILABLE";
        }
        if (!provider.simulated() && member.getCurrentIssuanceId() == null && initialIssuance.find(member).isEmpty()) {
            return "INITIAL_CREDENTIAL_NOT_LINKED";
        }
        if (!Instant.ofEpochSecond(now.getEpochSecond()).plusSeconds(31_536_000).isAfter(member.getExpiresAt())) {
            return "TERM_NOT_EXTENDED";
        }
        return null;
    }

    private String sourceProblem(MembershipRenewal renewal, Membership member, Society society, boolean requireCurrent) {
        if (!renewal.matchesSource(member)) {
            return "MEMBERSHIP_CHANGED";
        }
        if (member.getStatus() == MembershipStatus.REVOKED || member.getUser().getStatus() != UserStatus.ACTIVE
                || society.getStatus() != SocietyStatus.APPROVED || member.getJoinedAt().isAfter(clock.instant())
                || requireCurrent && !current(member, clock.instant())) {
            return "MEMBERSHIP_NOT_CURRENT";
        }
        return null;
    }

    private static boolean current(Membership membership, Instant now) {
        return membership.getStatus() == MembershipStatus.ACTIVE && !membership.getJoinedAt().isAfter(now)
                && (membership.getExpiresAt() == null || now.isBefore(membership.getExpiresAt()));
    }

    private static boolean sameDispatch(MembershipRenewal renewal, MembershipRenewalProvider.Dispatch dispatch) {
        return renewal.getValidFrom() != null && renewal.dispatch().equals(dispatch);
    }

    private static Prepared prepared(MembershipRenewal renewal, MembershipRenewalProvider.Dispatch dispatch) {
        return new Prepared(dispatch, renewal.getProviderRenewalId(), RenewalResponse.from(renewal, true));
    }

    private static Prepared unavailable(MembershipRenewal renewal, String reason) {
        return new Prepared(null, renewal.getProviderRenewalId(), RenewalResponse.from(renewal, true).unavailable(reason));
    }

    private static Instant micros(Instant now) {
        return now.truncatedTo(ChronoUnit.MICROS);
    }

    public record Prepared(MembershipRenewalProvider.Dispatch dispatch, String providerRenewalId, RenewalResponse response) { }

    private record Context(Society society, Membership member, MembershipRenewal renewal) { }
}
