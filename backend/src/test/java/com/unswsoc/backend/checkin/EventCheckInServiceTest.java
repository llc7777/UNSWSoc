package com.unswsoc.backend.checkin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.CredentialCheckResult;
import com.unswsoc.backend.entity.CredentialCheckAction;
import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.proof.CredWorksMembershipProofClient;
import com.unswsoc.backend.proof.MembershipProofProperties;
import com.unswsoc.backend.proof.MembershipProofResult;
import com.unswsoc.backend.proof.MembershipProofService;
import com.unswsoc.backend.proof.RedisMembershipProofStore;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.dao.TransientDataAccessResourceException;
import org.springframework.web.server.ResponseStatusException;

class EventCheckInServiceTest {
    private static final Instant NOW = Instant.parse("2026-11-04T05:00:00.123456789Z");
    private final UUID owner = UUID.randomUUID();
    private final UUID society = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private final UUID member = UUID.randomUUID();
    private final String request = UUID.randomUUID().toString();
    private final MembershipProofProperties config = new MembershipProofProperties("credworks", "http://localhost", "token",
            "configuration", "profile", "definition", "1", "SocietyMembershipCredential", "did:issuer", "did:verifier",
            "a".repeat(43), "b".repeat(43));
    private final RedisEventCheckInStore store = mock(RedisEventCheckInStore.class);
    private final CredWorksMembershipProofClient provider = mock(CredWorksMembershipProofClient.class);
    private final EventCheckInAccess access = mock(EventCheckInAccess.class);
    private final EventCheckInAdmission admission = mock(EventCheckInAdmission.class);
    private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
    private final EventRepository events = mock(EventRepository.class);
    private final AttendanceRecordRepository records = mock(AttendanceRecordRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final Event event = mock(Event.class);
    private final RedisMembershipProofStore.Claim claim = new RedisMembershipProofStore.Claim("CLAIMED", "fence", NOW,
            NOW.plusSeconds(120), "remote", "capability", "", "");
    private final CredWorksMembershipProofClient.Decision verified = new CredWorksMembershipProofClient.Decision(
            MembershipProofResult.Status.VERIFIED, null, member, society, BigDecimal.valueOf(NOW.plusSeconds(60).getEpochSecond()));
    private final EventCheckInService service = new EventCheckInService(config, store, provider, access, admission,
            events, records, memberships, checkLog, Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void ready() {
        when(access.event(society, eventId)).thenReturn(event);
        when(event.getStatus()).thenReturn(EventStatus.PUBLISHED);
        when(event.getStartsAt()).thenReturn(NOW.minusSeconds(60));
        when(event.getEndsAt()).thenReturn(NOW.plusSeconds(60));
        when(store.completed(eq(owner), eq(eventId), eq(request), any())).thenReturn(Optional.empty());
        when(store.claim(eq(owner), eq(eventId), eq(request), any(), any())).thenReturn(claim);
        when(store.isCurrent(eq(owner), eq(eventId), eq(request), any(), eq(claim.fence()), any())).thenReturn(true);
        when(provider.result(request, claim)).thenReturn(verified);
    }

    @Test
    void providerRestartEndsTheCheckWithoutAdmittingOrLoggingACredentialRefusal() {
        when(provider.result(request, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.EXPIRED, "PROVIDER_SESSION_LOST", null, null));
        when(store.finish(eq(owner), eq(eventId), eq(request), eq(claim.fence()), any(), any(), any())).thenReturn(true);
        var result = service.result(owner, society, eventId, request);
        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.EXPIRED);
        assertThat(result.reasonCode()).isEqualTo("PROVIDER_SESSION_LOST");
        assertThat(result.checkedInAt()).isNull();
        verify(store).finish(eq(owner), eq(eventId), eq(request), eq(claim.fence()), any(), any(), eq(result));
        verifyNoInteractions(admission, records, checkLog);
    }

    @Test
    void transientDatabaseFailureLeavesTheSameProofAvailableForRetry() {
        when(admission.admit(owner, society, eventId, request, claim, verified))
                .thenThrow(new TransientDataAccessResourceException("temporary database failure"));
        assertThat(service.result(owner, society, eventId, request).status()).isEqualTo(EventCheckInResult.Status.UNAVAILABLE);
        verify(store).release(eq(owner), eq(eventId), eq(request), eq(claim.fence()), any(), eq(false));
        verify(store, never()).finish(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void staleEvidenceAfterRollbackCompletesRefusalSoTheNextAttendeeCanStartImmediately() {
        when(admission.admit(owner, society, eventId, request, claim, verified))
                .thenThrow(new EventCheckInAdmission.CheckExpiredException("EVIDENCE_STALE"));
        when(store.finish(eq(owner), eq(eventId), eq(request), eq(claim.fence()), any(), any(), any())).thenReturn(true);
        var result = service.result(owner, society, eventId, request);
        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.REFUSED);
        assertThat(result.reasonCode()).isEqualTo("EVIDENCE_STALE");
        verify(store, never()).release(any(), any(), any(), any(), any(), anyBoolean());
        verify(checkLog).record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED, "EVIDENCE_STALE",
                owner, society, eventId);
    }

    @Test
    void admissionOutcomesAreLogged() {
        var admitted = new EventCheckInResult(request, EventCheckInResult.Status.ADMITTED, null, false, NOW, "Member");
        when(admission.admit(owner, society, eventId, request, claim, verified)).thenReturn(admitted);
        assertThat(service.result(owner, society, eventId, request)).isEqualTo(admitted);
        verify(checkLog).record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.PASSED,
                CredentialCheckLog.VERIFIED, owner, society, eventId);

        var already = new EventCheckInResult(request, EventCheckInResult.Status.ALREADY_CHECKED_IN, null, false, NOW,
                "Member");
        when(admission.admit(owner, society, eventId, request, claim, verified)).thenReturn(already);
        assertThat(service.result(owner, society, eventId, request)).isEqualTo(already);
        verify(checkLog, org.mockito.Mockito.times(2)).record(CredentialCheckAction.EVENT_CHECK_IN,
                CredentialCheckResult.PASSED, CredentialCheckLog.VERIFIED, owner, society, eventId);

        // Admission can refuse after the provider verified the proof; that verdict is logged too
        var refused = new EventCheckInResult(request, EventCheckInResult.Status.REFUSED, "MEMBERSHIP_NOT_CURRENT",
                false, null, null);
        when(admission.admit(owner, society, eventId, request, claim, verified)).thenReturn(refused);
        assertThat(service.result(owner, society, eventId, request)).isEqualTo(refused);
        verify(checkLog).record(CredentialCheckAction.EVENT_CHECK_IN, CredentialCheckResult.REFUSED,
                "MEMBERSHIP_NOT_CURRENT", owner, society, eventId);
    }

    @Test
    void aLostFenceCannotProduceATerminalRefusalOrPersistAttendance() {
        when(store.isCurrent(eq(owner), eq(eventId), eq(request), any(), eq(claim.fence()), any())).thenReturn(false);
        var result = service.result(owner, society, eventId, request);
        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.UNAVAILABLE);
        assertThat(result.reasonCode()).isEqualTo("CHECK_EXPIRED");
        verifyNoInteractions(admission);
    }

    @Test
    void sessionExpiringDuringProviderResolutionNeverReachesAdmission() {
        Clock clock = mock(Clock.class);
        when(clock.instant()).thenReturn(NOW);
        when(provider.result(request, claim)).thenAnswer(ignored -> {
            when(clock.instant()).thenReturn(claim.expiresAt());
            return verified;
        });
        var delayed = new EventCheckInService(config, store, provider, access, admission, events, records,
                memberships, checkLog, clock);
        assertThat(delayed.result(owner, society, eventId, request).status()).isEqualTo(EventCheckInResult.Status.EXPIRED);
        verifyNoInteractions(admission);
    }

    @Test
    void pendingAndProviderFailureReleaseTheLeaseWithoutCompletingOrWriting() {
        when(provider.result(request, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.PENDING, null, null, null));
        assertThat(service.result(owner, society, eventId, request).status()).isEqualTo(EventCheckInResult.Status.PENDING);
        when(provider.result(request, claim)).thenThrow(new IllegalStateException("remote payload must stay private"));
        var unavailable = service.result(owner, society, eventId, request);
        assertThat(unavailable.status()).isEqualTo(EventCheckInResult.Status.UNAVAILABLE);
        assertThat(unavailable.toString()).doesNotContain("remote payload");
        verifyNoInteractions(admission, checkLog);
        verify(store, never()).finish(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void completedDecisionIsSingleUseAndRealModeRejectsClientSuppliedSimulation() {
        var completed = new EventCheckInResult(request, EventCheckInResult.Status.ADMITTED, null, false, NOW, "Member");
        when(store.completed(eq(owner), eq(eventId), eq(request), any())).thenReturn(Optional.of(completed));
        assertThat(service.result(owner, society, eventId, request)).isEqualTo(completed);
        verifyNoInteractions(provider, admission);
        assertThatThrownBy(() -> service.simulate(owner, society, eventId, request, member, MembershipProofService.Outcome.VALID))
                .isInstanceOf(ResponseStatusException.class);
        verify(store, never()).answer(any(), any(), any(), any(), any(), any(), any());
    }

    @Test
    void simulatedWalletCapturesTheSelectedMembershipsCurrentCredentialReference() {
        var simulated = mock(MembershipProofProperties.class);
        when(simulated.simulated()).thenReturn(true);
        when(simulated.fingerprint()).thenReturn("simulated-config");
        Membership selected = mock(Membership.class);
        UUID reference = UUID.randomUUID();
        when(selected.getEffectiveCredentialReference()).thenReturn(reference);
        when(memberships.findById(member)).thenReturn(Optional.of(selected));
        var simulation = new EventCheckInService(simulated, store, provider, access, admission,
                events, records, memberships, checkLog, Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(simulation.simulate(owner, society, eventId, request, member, MembershipProofService.Outcome.VALID)
                .status()).isEqualTo(EventCheckInResult.Status.PENDING);

        verify(store).answer(eq(owner), eq(eventId), eq(request), any(), eq(NOW), eq("VALID"), eq(reference));
        verifyNoInteractions(provider, admission);
    }

    @Test
    void eventWindowEndIsExclusiveAndClosedEventsCannotAllocate() {
        assertThat(EventCheckInAccess.running(event, NOW.minusSeconds(60))).isTrue();
        assertThat(EventCheckInAccess.running(event, NOW.plusSeconds(60))).isFalse();
        when(event.getStatus()).thenReturn(EventStatus.COMPLETED);
        assertThatThrownBy(() -> service.start(owner, society, eventId)).isInstanceOf(ResponseStatusException.class);
        verifyNoInteractions(provider, admission);
        verify(store, never()).start(any(), any(), any(), any());
    }
}
