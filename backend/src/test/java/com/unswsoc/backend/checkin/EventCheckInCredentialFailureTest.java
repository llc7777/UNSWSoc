package com.unswsoc.backend.checkin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.proof.CredWorksMembershipProofClient;
import com.unswsoc.backend.proof.MembershipProofProperties;
import com.unswsoc.backend.proof.MembershipProofResult;
import com.unswsoc.backend.proof.RedisMembershipProofStore;
import com.unswsoc.backend.repository.AttendanceRecordRepository;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.service.CredentialCheckLog;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Credential failures for event check-in (H18CBANANA-23), the Check-in column of #36's coverage table.
 * Every failure is refused or expired before admission, so no attendance can be recorded on it.
 */
class EventCheckInCredentialFailureTest {
    private static final Instant NOW = Instant.parse("2026-11-04T05:00:00.123456789Z");
    private final UUID owner = UUID.randomUUID();
    private final UUID society = UUID.randomUUID();
    private final UUID eventId = UUID.randomUUID();
    private final String request = UUID.randomUUID().toString();
    private final MembershipProofProperties config = new MembershipProofProperties("credworks", "http://localhost",
            "token", "configuration", "profile", "definition", "1", "SocietyMembershipCredential", "did:issuer",
            "did:verifier", "a".repeat(43), "b".repeat(43));
    private final RedisEventCheckInStore store = mock(RedisEventCheckInStore.class);
    private final CredWorksMembershipProofClient provider = mock(CredWorksMembershipProofClient.class);
    private final EventCheckInAccess access = mock(EventCheckInAccess.class);
    private final EventCheckInAdmission admission = mock(EventCheckInAdmission.class);
    private final Event event = mock(Event.class);
    private final RedisMembershipProofStore.Claim claim = new RedisMembershipProofStore.Claim("CLAIMED", "fence", NOW,
            NOW.plusSeconds(120), "remote", "capability", "", "");
    private final EventCheckInService service = new EventCheckInService(config, store, provider, access, admission,
            mock(EventRepository.class), mock(AttendanceRecordRepository.class), mock(MembershipRepository.class),
            mock(CredentialCheckLog.class),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void runningEventAndOpenRequest() {
        when(access.event(society, eventId)).thenReturn(event);
        when(event.getStatus()).thenReturn(EventStatus.PUBLISHED);
        when(event.getStartsAt()).thenReturn(NOW.minusSeconds(60));
        when(event.getEndsAt()).thenReturn(NOW.plusSeconds(60));
        when(store.completed(eq(owner), eq(eventId), eq(request), any())).thenReturn(Optional.empty());
        when(store.claim(eq(owner), eq(eventId), eq(request), any(), any())).thenReturn(claim);
        when(store.isCurrent(eq(owner), eq(eventId), eq(request), any(), eq(claim.fence()), any())).thenReturn(true);
        when(store.finish(eq(owner), eq(eventId), eq(request), eq(claim.fence()), any(), any(), any()))
                .thenReturn(true);
    }

    @ParameterizedTest(name = "provider refuses with {0}")
    @ValueSource(strings = {"FRESHNESS_CHECK_FAILED", "STATUS_CHECK_FAILED", "SOCIETY_MISMATCH",
        "ISSUER_NOT_AUTHORIZED", "INVALID_SIGNATURE", "BINDING_CHECK_FAILED"})
    void refusedCredentialIsNeverAdmitted(String code) {
        when(provider.result(request, claim)).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.REFUSED, code, null, null));

        var result = service.result(owner, society, eventId, request);

        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.REFUSED);
        assertThat(result.reasonCode()).isEqualTo(code);
        assertThat(result.checkedInAt()).isNull();
        verifyNoInteractions(admission);
        verify(store).finish(eq(owner), eq(eventId), eq(request), eq(claim.fence()), any(), any(), any());
    }

    @Test
    void timedOutRequestIsNeverAdmitted() {
        when(store.claim(eq(owner), eq(eventId), eq(request), any(), any())).thenReturn(
                new RedisMembershipProofStore.Claim("EXPIRED", null, null, null, null, null, null, null));

        var result = service.result(owner, society, eventId, request);

        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.EXPIRED);
        assertThat(result.reasonCode()).isEqualTo("SESSION_EXPIRED");
        verifyNoInteractions(provider, admission);
    }

    @Test
    void replayedRequestWithNoStoredDecisionIsNotAdmittedAgain() {
        // A finished request is no longer CLAIMED, so presenting it again can't produce a second admission
        when(store.claim(eq(owner), eq(eventId), eq(request), any(), any())).thenReturn(
                new RedisMembershipProofStore.Claim("COMPLETED", null, null, null, null, null, null, null));

        var result = service.result(owner, society, eventId, request);

        assertThat(result.status()).isEqualTo(EventCheckInResult.Status.UNAVAILABLE);
        assertThat(result.reasonCode()).isEqualTo("CHECK_EXPIRED");
        verifyNoInteractions(provider, admission);
    }
}
