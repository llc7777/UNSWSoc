package com.unswsoc.backend.checkin;

import com.unswsoc.backend.entity.AttendanceRecord;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.proof.CredWorksMembershipProofClient;
import com.unswsoc.backend.proof.MembershipProofProperties;
import com.unswsoc.backend.proof.RedisMembershipProofStore;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;

/** Database admission is separated from remote verification so locks never span a provider request. */
@Service
public class EventCheckInAdmission {
    private final MembershipProofProperties config;
    private final RedisEventCheckInStore store;
    private final SocietyRepository societies;
    private final EventRepository events;
    private final UserRepository users;
    private final MembershipRepository memberships;
    private final RoleAssignmentRepository roles;
    private final AttendanceRecordRepository attendance;
    private final CredentialVerificationResultRepository verifications;
    private final Clock clock;

    public EventCheckInAdmission(MembershipProofProperties config, RedisEventCheckInStore store,
            SocietyRepository societies, EventRepository events, UserRepository users, MembershipRepository memberships,
            RoleAssignmentRepository roles, AttendanceRecordRepository attendance,
            CredentialVerificationResultRepository verifications, Clock clock) {
        this.config = config;
        this.store = store;
        this.societies = societies;
        this.events = events;
        this.users = users;
        this.memberships = memberships;
        this.roles = roles;
        this.attendance = attendance;
        this.verifications = verifications;
        this.clock = clock;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public EventCheckInResult admit(UUID owner, UUID societyId, UUID eventId, String request,
            RedisMembershipProofStore.Claim claim, CredWorksMembershipProofClient.Decision proof) {
        var society = societies.findLockedById(societyId)
                .orElseThrow(() -> new AccessDeniedException("Society is unavailable"));
        Event event = events.findLockedById(eventId).filter(value -> societyId.equals(value.getSociety().getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
        // All door sessions acquire the same event lock before checking attendance.
        // Shared users are locked in stable order even when they attend events in different societies.
        UUID holderId = memberships.findCheckInHolderId(proof.membership()).orElse(owner);
        User first = users.findLockedById(owner.compareTo(holderId) <= 0 ? owner : holderId).orElse(null);
        User second = owner.equals(holderId) ? first
                : users.findLockedById(owner.compareTo(holderId) <= 0 ? holderId : owner).orElse(null);
        User executive = owner.compareTo(holderId) <= 0 ? first : second;
        User holder = owner.compareTo(holderId) <= 0 ? second : first;
        Membership executiveMembership = memberships.findLockedByUserIdAndSocietyId(owner, societyId).orElse(null);
        if (executive == null || executive.getStatus() != UserStatus.ACTIVE
                || society.getStatus() != SocietyStatus.APPROVED || executiveMembership == null
                || !EventCheckInAccess.current(executiveMembership, clock.instant())
                || !roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)) {
            throw new AccessDeniedException("Executive authorization is no longer current");
        }
        Membership member = memberships.findLockedByEffectiveCredentialReference(proof.membership()).orElse(null);
        Instant now = clock.instant();
        if (!EventCheckInAccess.running(event, now)) {
            return terminal(owner, eventId, request, claim, refused(request, "EVENT_NOT_RUNNING"), null, event, executiveMembership);
        }
        if (!societyId.equals(proof.society()) || member == null || !societyId.equals(member.getSociety().getId())
                || holder == null || !holderId.equals(member.getUser().getId())) {
            return terminal(owner, eventId, request, claim, refused(request, "SOCIETY_MISMATCH"), null, event, executiveMembership);
        }
        if (holder.getStatus() != UserStatus.ACTIVE || !EventCheckInAccess.current(member, now)) {
            return terminal(owner, eventId, request, claim, refused(request, "MEMBERSHIP_NOT_CURRENT"), null, event, executiveMembership);
        }
        assertFresh(owner, eventId, request, claim, proof.deadline(), event, executiveMembership, member);
        var existing = attendance.findByEventIdAndUserId(eventId, holderId);
        if (existing.isPresent()) {
            return terminal(owner, eventId, request, claim, new EventCheckInResult(request,
                    EventCheckInResult.Status.ALREADY_CHECKED_IN, null, config.simulated(),
                    existing.get().getCheckedInAt(), holder.getDisplayName()), proof.deadline(), event, executiveMembership, member);
        }
        Instant checkedInAt = now.truncatedTo(ChronoUnit.MICROS);
        var verification = verifications.save(new CredentialVerificationResult(holder, null,
                VerificationPurpose.EVENT_CHECK_IN, VerificationStatus.VALID, checkedInAt));
        var record = attendance.saveAndFlush(new AttendanceRecord(event, holder, verification, checkedInAt));
        return terminal(owner, eventId, request, claim, new EventCheckInResult(request,
                EventCheckInResult.Status.ADMITTED, null, config.simulated(), record.getCheckedInAt(), holder.getDisplayName()),
                proof.deadline(), event, executiveMembership, member);
    }

    private EventCheckInResult terminal(UUID owner, UUID eventId, String request, RedisMembershipProofStore.Claim claim,
            EventCheckInResult result, BigDecimal deadline, Event event, Membership... terms) {
        AtomicBoolean deliberateRefusal = new AtomicBoolean();
        TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
            @Override
            public void beforeCommit(boolean readOnly) {
                if (result.status() == EventCheckInResult.Status.ADMITTED
                        || result.status() == EventCheckInResult.Status.ALREADY_CHECKED_IN) {
                    try {
                        assertFresh(owner, eventId, request, claim, deadline, event, terms);
                    } catch (CheckExpiredException stale) {
                        deliberateRefusal.set(true);
                        throw stale;
                    }
                }
            }

            @Override
            public void afterCommit() {
                // Commit already happened. Redis failure must not turn durable admission into a database retry.
                try {
                    store.finish(owner, eventId, request, claim.fence(),
                            EventCheckInAccess.binding(config, event.getSociety().getId(), eventId), clock.instant(), result);
                } catch (RuntimeException unavailable) {
                    // The next proof retry still resolves against the unique attendance row.
                }
            }

            @Override
            public void afterCompletion(int status) {
                if (status != STATUS_COMMITTED && !deliberateRefusal.get()) {
                    try {
                        store.release(owner, eventId, request, claim.fence(), clock.instant(), false);
                    } catch (RuntimeException unavailable) {
                        // The bounded lease permits retry when Redis recovers.
                    }
                }
            }
        });
        return result;
    }

    private void assertFresh(UUID owner, UUID eventId, String request, RedisMembershipProofStore.Claim claim,
            BigDecimal deadline, Event event, Membership... terms) {
        Instant now = clock.instant();
        BigDecimal current = BigDecimal.valueOf(now.getEpochSecond()).add(BigDecimal.valueOf(now.getNano(), 9));
        if (deadline == null || deadline.compareTo(current) <= 0) {
            throw new CheckExpiredException("EVIDENCE_STALE");
        }
        if (!now.isBefore(claim.expiresAt()) || !store.isCurrent(owner, eventId, request,
                EventCheckInAccess.binding(config, event.getSociety().getId(), eventId), claim.fence(), now)) {
            throw new CheckExpiredException("CHECK_EXPIRED");
        }
        if (!EventCheckInAccess.running(event, now)) {
            throw new CheckExpiredException("EVENT_NOT_RUNNING");
        }
        for (Membership term : terms) {
            if (!EventCheckInAccess.current(term, now)) {
                throw new CheckExpiredException("MEMBERSHIP_NOT_CURRENT");
            }
        }
    }

    private EventCheckInResult refused(String request, String reason) {
        return new EventCheckInResult(request, EventCheckInResult.Status.REFUSED, reason, config.simulated(), null, null);
    }

    public static class CheckExpiredException extends RuntimeException {
        public CheckExpiredException(String reason) {
            super(reason);
        }
    }
}
