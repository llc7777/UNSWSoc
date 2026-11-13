package com.unswsoc.backend.checkin;

import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.proof.CredWorksMembershipProofClient;
import com.unswsoc.backend.proof.MembershipProofProperties;
import com.unswsoc.backend.proof.MembershipProofRequest;
import com.unswsoc.backend.proof.MembershipProofResult;
import com.unswsoc.backend.proof.MembershipProofService;
import com.unswsoc.backend.proof.RedisMembershipProofStore;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.service.CredentialCheckLog;
import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Service
@EnableConfigurationProperties(MembershipProofProperties.class)
public class EventCheckInService {
    private final MembershipProofProperties config;
    private final RedisEventCheckInStore store;
    private final CredWorksMembershipProofClient provider;
    private final EventCheckInAccess access;
    private final EventCheckInAdmission admission;
    private final EventRepository events;
    private final AttendanceRecordRepository attendance;
    private final MembershipRepository memberships;
    private final CredentialCheckLog checkLog;
    private final Clock clock;

    public EventCheckInService(MembershipProofProperties config, RedisEventCheckInStore store,
            CredWorksMembershipProofClient provider, EventCheckInAccess access, EventCheckInAdmission admission,
            EventRepository events, AttendanceRecordRepository attendance, MembershipRepository memberships,
            CredentialCheckLog checkLog, Clock clock) {
        this.config = config;
        this.store = store;
        this.provider = provider;
        this.access = access;
        this.admission = admission;
        this.events = events;
        this.attendance = attendance;
        this.memberships = memberships;
        this.checkLog = checkLog;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public List<EventCheckInEvent> events(UUID owner, UUID society) {
        access.authorize(owner, society);
        Instant now = clock.instant();
        return events.findAllBySocietyIdOrderByStartsAtDesc(society).stream()
                .map(event -> new EventCheckInEvent(event.getId(), event.getTitle(), event.getLocation(),
                        event.getStartsAt(), event.getEndsAt(), event.getStatus(), EventCheckInAccess.running(event, now)))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<EventAttendance> attendance(UUID owner, UUID society, UUID event) {
        access.authorize(owner, society);
        access.event(society, event);
        return attendance.findAllByEventIdOrderByCheckedInAtDesc(event).stream()
                .map(record -> new EventAttendance(record.getId(), record.getUser().getDisplayName(), record.getCheckedInAt()))
                .toList();
    }

    public MembershipProofRequest start(UUID owner, UUID society, UUID eventId) {
        access.authorize(owner, society);
        var event = access.event(society, eventId);
        Instant now = clock.instant();
        if (!EventCheckInAccess.running(event, now)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Event check-in is open only while the event is running");
        }
        if (!config.configured()) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership proof is not configured");
        }
        var allocation = store.start(owner, eventId, EventCheckInAccess.binding(config, society, eventId), now);
        if (allocation.existing() != null) {
            var existing = allocation.existing();
            return new MembershipProofRequest(existing.requestId(), existing.walletUri(), existing.requestedClaims(),
                    existing.expiresAt(), config.simulated());
        }
        String request = UUID.randomUUID().toString();
        try {
            var created = config.simulated()
                    ? new CredWorksMembershipProofClient.Created("", "", URI.create("urn:unswsoc:simulated-check-in:" + request),
                            now.plusSeconds(120))
                    : provider.start(request, now, "Check in to " + event.getTitle() + " using current society membership");
            store.publish(owner, eventId, allocation.fence(), request, created.uri(), now, created.expiresAt(),
                    created.sessionId(), created.capability(), clock.instant());
            return new MembershipProofRequest(request, created.uri(), MembershipProofRequest.CLAIMS,
                    created.expiresAt(), config.simulated());
        } catch (ResponseStatusException failure) {
            throw failure;
        } catch (RuntimeException unavailable) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "Membership verifier is unavailable");
        }
    }

    public EventCheckInResult result(UUID owner, UUID society, UUID event, String request) {
        access.authorize(owner, society);
        access.event(society, event);
        String binding = EventCheckInAccess.binding(config, society, event);
        var completed = store.completed(owner, event, request, binding);
        if (completed.isPresent()) {
            return completed.get();
        }
        var claim = store.claim(owner, event, request, binding, clock.instant());
        if (!"CLAIMED".equals(claim.state())) {
            return switch (claim.state()) {
                case "BUSY" -> response(request, EventCheckInResult.Status.PENDING, null);
                case "EXPIRED" -> response(request, EventCheckInResult.Status.EXPIRED, "SESSION_EXPIRED");
                case "COMPLETED" -> store.completed(owner, event, request, binding)
                        .orElseGet(() -> response(request, EventCheckInResult.Status.UNAVAILABLE, "CHECK_EXPIRED"));
                default -> response(request, EventCheckInResult.Status.UNAVAILABLE, "CONFIGURATION_CHANGED");
            };
        }
        try {
            var proof = config.simulated() ? simulated(claim, society)
                    : config.configured() ? provider.result(request, claim)
                    : decision(MembershipProofResult.Status.UNAVAILABLE, "PROVIDER_UNAVAILABLE");
            if (!clock.instant().isBefore(claim.expiresAt())) {
                release(owner, event, request, claim);
                return response(request, EventCheckInResult.Status.EXPIRED, "SESSION_EXPIRED");
            }
            if (!store.isCurrent(owner, event, request, binding, claim.fence(), clock.instant())) {
                release(owner, event, request, claim);
                return response(request, EventCheckInResult.Status.UNAVAILABLE, "CHECK_EXPIRED");
            }
            if (proof.status() == MembershipProofResult.Status.VERIFIED) {
                var admitted = admission.admit(owner, society, event, request, claim, proof);
                recordAdmission(owner, society, event, admitted);
                return admitted;
            }
            EventCheckInResult result = switch (proof.status()) {
                case PENDING -> response(request, EventCheckInResult.Status.PENDING, null);
                case REFUSED -> response(request, EventCheckInResult.Status.REFUSED, proof.reason());
                case EXPIRED -> response(request, EventCheckInResult.Status.EXPIRED, proof.reason());
                default -> response(request, EventCheckInResult.Status.UNAVAILABLE, proof.reason());
            };
            if (result.status() == EventCheckInResult.Status.REFUSED || result.status() == EventCheckInResult.Status.EXPIRED) {
                if (!store.finish(owner, event, request, claim.fence(), binding, clock.instant(), result)) {
                    return response(request, EventCheckInResult.Status.UNAVAILABLE, "CHECK_EXPIRED");
                }
                if (result.status() == EventCheckInResult.Status.REFUSED) {
                    recordRefused(owner, society, event, result.reasonCode());
                }
            } else {
                release(owner, event, request, claim);
            }
            return result;
        } catch (AccessDeniedException | ResponseStatusException denied) {
            release(owner, event, request, claim);
            throw denied;
        } catch (EventCheckInAdmission.CheckExpiredException stale) {
            EventCheckInResult refused = response(request, EventCheckInResult.Status.REFUSED, stale.getMessage());
            try {
                if (store.finish(owner, event, request, claim.fence(), binding, clock.instant(), refused)) {
                    recordRefused(owner, society, event, refused.reasonCode());
                    return refused;
                }
            } catch (RuntimeException unavailable) {
                release(owner, event, request, claim);
            }
            return response(request, EventCheckInResult.Status.UNAVAILABLE, "CHECK_EXPIRED");
        } catch (RuntimeException unavailable) {
            release(owner, event, request, claim);
            return response(request, EventCheckInResult.Status.UNAVAILABLE, "PROVIDER_UNAVAILABLE");
        }
    }

    public EventCheckInResult simulate(UUID owner, UUID society, UUID event, String request, UUID membership,
            MembershipProofService.Outcome outcome) {
        access.authorize(owner, society);
        access.event(society, event);
        if (!config.simulated()) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Simulated event check-in is disabled");
        }
        // The test picker supplies the stable local row ID; a wallet discloses its current credential reference.
        // Capture that reference when answered so a later renewal cannot silently refresh an earlier proof.
        UUID reference = outcome == MembershipProofService.Outcome.VALID
                ? memberships.findById(membership).map(Membership::getEffectiveCredentialReference).orElse(membership)
                : membership;
        store.answer(owner, event, request, EventCheckInAccess.binding(config, society, event), clock.instant(),
                outcome.name(), reference);
        return result(owner, society, event, request);
    }

    private CredWorksMembershipProofClient.Decision simulated(RedisMembershipProofStore.Claim claim, UUID society) {
        if (claim.outcome().isEmpty()) {
            return decision(MembershipProofResult.Status.PENDING, null);
        }
        return switch (MembershipProofService.Outcome.valueOf(claim.outcome())) {
            case VALID -> new CredWorksMembershipProofClient.Decision(MembershipProofResult.Status.VERIFIED, null,
                    UUID.fromString(claim.membership()), society, seconds(claim.expiresAt()));
            case SERVICE_UNAVAILABLE -> decision(MembershipProofResult.Status.UNAVAILABLE, "PROVIDER_UNAVAILABLE");
            case EXPIRED -> decision(MembershipProofResult.Status.REFUSED, "FRESHNESS_CHECK_FAILED");
            case REVOKED -> decision(MembershipProofResult.Status.REFUSED, "STATUS_CHECK_FAILED");
            case WRONG_SOCIETY -> decision(MembershipProofResult.Status.REFUSED, "SOCIETY_MISMATCH");
            case INVALID -> decision(MembershipProofResult.Status.REFUSED, "RESULT_INVALID");
        };
    }

    /**
     * One log entry per finished check, by the poll that finished the request. Admission has committed by now, and
     * it can refuse as well as admit (the membership or event changed during the check), so both are logged. The
     * credential check passed whether the attendee was newly admitted or already checked in. Pending, unavailable
     * and expired answers are not a verdict on a credential, so they are not logged.
     */
    private void recordAdmission(UUID owner, UUID society, UUID event, EventCheckInResult admitted) {
        if (admitted.status() == EventCheckInResult.Status.ADMITTED
                || admitted.status() == EventCheckInResult.Status.ALREADY_CHECKED_IN) {
            checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.PASSED,
                    CredentialCheckLog.VERIFIED, owner, society, event);
        } else if (admitted.status() == EventCheckInResult.Status.REFUSED) {
            recordRefused(owner, society, event, admitted.reasonCode());
        }
    }

    private void recordRefused(UUID owner, UUID society, UUID event, String reason) {
        checkLog.record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED, reason, owner, society,
                event);
    }

    private void release(UUID owner, UUID event, String request, RedisMembershipProofStore.Claim claim) {
        try {
            store.release(owner, event, request, claim.fence(), clock.instant(), false);
        } catch (RuntimeException unavailable) {
            // Leases are bounded; a transient Redis failure must not consume a valid proof.
        }
    }

    private EventCheckInResult response(String request, EventCheckInResult.Status status, String reason) {
        return new EventCheckInResult(request, status, reason, config.simulated(), null, null);
    }

    private static CredWorksMembershipProofClient.Decision decision(MembershipProofResult.Status status, String reason) {
        return new CredWorksMembershipProofClient.Decision(status, reason, null, null);
    }

    private static BigDecimal seconds(Instant instant) {
        return BigDecimal.valueOf(instant.getEpochSecond()).add(BigDecimal.valueOf(instant.getNano(), 9));
    }
}
