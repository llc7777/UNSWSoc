package com.unswsoc.backend.proof;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.service.CredentialCheckLog;
import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipProofSnapshot;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class MembershipProofServiceTest {
    private final RedisMembershipProofStore store = mock(RedisMembershipProofStore.class);
    private final CredWorksMembershipProofClient provider = mock(CredWorksMembershipProofClient.class);
    private final MembershipRepository members = mock(MembershipRepository.class);
    private final RoleAssignmentRepository roles = mock(RoleAssignmentRepository.class);
    private final CredentialCheckLog checkLog = mock(CredentialCheckLog.class);
    private final SocietyRepository societies = mock(SocietyRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final UUID owner = UUID.randomUUID();
    private final UUID societyId = CredWorksMembershipProofClientTest.SOCIETY;
    private final String request = CredWorksMembershipProofClientTest.REQUEST;
    private final java.time.Instant now = CredWorksMembershipProofClientTest.NOW;
    private final MembershipProofService service = new MembershipProofService(CredWorksMembershipProofClientTest.CONFIG,
            store, provider, members, new AccessPolicy(roles), societies, users, checkLog, Clock.fixed(now, ZoneOffset.UTC));

    @Test
    void repeatReadsRecheckRevocationAccountSocietyAndTimeInsteadOfCachingSuccess() {
        User executive = new User("Executive", "executive@test.invalid", UserStatus.ACTIVE);
        User holder = new User("Holder", "holder@test.invalid", UserStatus.ACTIVE);
        Society society = mock(Society.class);
        when(society.getId()).thenReturn(societyId);
        when(society.getStatus()).thenReturn(SocietyStatus.APPROVED);
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)).thenReturn(true);
        when(users.findById(owner)).thenReturn(Optional.of(executive));
        when(societies.findById(societyId)).thenReturn(Optional.of(society));
        var claim = CredWorksMembershipProofClientTest.claim();
        when(store.claim(eq(owner), eq(societyId), eq(request), any(), any())).thenReturn(claim);
        when(store.release(eq(owner), eq(societyId), eq(request), eq(claim.fence()), any(), anyBoolean())).thenReturn(true);
        when(provider.result(eq(request), eq(claim))).thenReturn(new CredWorksMembershipProofClient.Decision(
                MembershipProofResult.Status.VERIFIED, null, CredWorksMembershipProofClientTest.MEMBER, societyId,
                java.math.BigDecimal.valueOf(now.plusSeconds(60).getEpochSecond())));
        Membership current = new Membership(holder, society, MembershipStatus.ACTIVE, now.minusSeconds(30), now.plusSeconds(30));
        when(members.findProofSnapshot(CredWorksMembershipProofClientTest.MEMBER, owner, RoleName.EXECUTIVE))
                .thenAnswer(ignored -> Optional.of(snapshot(current)));
        assertThat(service.result(owner, societyId, request).status()).isEqualTo(MembershipProofResult.Status.VERIFIED);
        holder.setStatus(UserStatus.SUSPENDED);
        assertThat(service.result(owner, societyId, request).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        holder.setStatus(UserStatus.ACTIVE);
        for (Membership invalid : new Membership[] {
                new Membership(holder, society, MembershipStatus.REVOKED, now.minusSeconds(30), now.plusSeconds(30)),
                new Membership(holder, society, MembershipStatus.ACTIVE, now.minusSeconds(30), now),
                new Membership(holder, society, MembershipStatus.ACTIVE, now.plusSeconds(1), now.plusSeconds(30))}) {
            when(members.findProofSnapshot(CredWorksMembershipProofClientTest.MEMBER, owner, RoleName.EXECUTIVE))
                    .thenAnswer(ignored -> Optional.of(snapshot(invalid)));
            assertThat(service.result(owner, societyId, request).status()).isEqualTo(MembershipProofResult.Status.REFUSED);
        }
        when(members.findProofSnapshot(CredWorksMembershipProofClientTest.MEMBER, owner, RoleName.EXECUTIVE))
                .thenAnswer(ignored -> Optional.of(snapshot(current)));
        var slowClock = mock(Clock.class);
        when(slowClock.instant()).thenReturn(now);
        var slowService = new MembershipProofService(CredWorksMembershipProofClientTest.CONFIG, store, provider,
                members, new AccessPolicy(roles), societies, users, checkLog, slowClock);
        when(store.release(eq(owner), eq(societyId), eq(request), eq(claim.fence()), any(), anyBoolean()))
                .thenAnswer(ignored -> {
                    when(slowClock.instant()).thenReturn(now.plusSeconds(60));
                    return true;
                });
        assertThat(slowService.result(owner, societyId, request).reasonCode()).isEqualTo("EVIDENCE_STALE");
    }

    private MembershipProofSnapshot snapshot(Membership member) {
        return new MembershipProofSnapshot(member.getSociety().getId(), member.getStatus(), member.getJoinedAt(),
                member.getExpiresAt(), member.getUser().getStatus(), member.getSociety().getStatus(), UserStatus.ACTIVE, owner);
    }

    @Test
    void nonExecutiveCannotAllocateOrConsumeAndRealModeCannotSimulate() {
        assertThatThrownBy(() -> service.start(owner, societyId)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.result(owner, societyId, request)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.simulate(owner, societyId, request, UUID.randomUUID(), MembershipProofService.Outcome.VALID))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(store, provider, members);
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)).thenReturn(true);
        when(users.findById(owner)).thenReturn(Optional.of(new User("Executive", "exec@test.invalid", UserStatus.ACTIVE)));
        when(societies.findById(societyId)).thenReturn(Optional.of(new Society("test", "Test", "", SocietyStatus.APPROVED)));
        assertThatThrownBy(() -> service.simulate(owner, societyId, request, UUID.randomUUID(), MembershipProofService.Outcome.VALID))
                .isInstanceOf(org.springframework.web.server.ResponseStatusException.class);
        verifyNoInteractions(store, provider, members);
    }

    @Test
    void anExecutiveMembershipCheckAsksOnlyForTheMembershipClaims() {
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)).thenReturn(true);
        when(users.findById(owner)).thenReturn(Optional.of(new User("Executive", "exec@test.invalid", UserStatus.ACTIVE)));
        when(societies.findById(societyId)).thenReturn(Optional.of(new Society("test", "Test", "", SocietyStatus.APPROVED)));
        when(store.start(eq(owner), eq(societyId), any(), any()))
                .thenReturn(new RedisMembershipProofStore.Allocation("fence", null));
        when(provider.start(any(), eq(now))).thenReturn(new CredWorksMembershipProofClient.Created("session",
                "capability", java.net.URI.create("openid4vp://authorize"), now.plusSeconds(120)));

        assertThat(service.start(owner, societyId).requestedClaims())
                .containsExactly("membership_id", "society_id", "member");
    }
}
