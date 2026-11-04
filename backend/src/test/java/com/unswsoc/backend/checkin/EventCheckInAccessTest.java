package com.unswsoc.backend.checkin;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

class EventCheckInAccessTest {
    private static final Instant NOW = Instant.parse("2026-11-04T05:00:00Z");
    private final UUID owner = UUID.randomUUID();
    private final UUID societyId = UUID.randomUUID();
    private final RoleAssignmentRepository roles = mock(RoleAssignmentRepository.class);
    private final SocietyRepository societies = mock(SocietyRepository.class);
    private final UserRepository users = mock(UserRepository.class);
    private final MembershipRepository memberships = mock(MembershipRepository.class);
    private final EventRepository events = mock(EventRepository.class);
    private final User executive = new User("Executive", "executive@test.invalid", UserStatus.ACTIVE);
    private final Society society = new Society("club", "Club", "About", SocietyStatus.APPROVED);
    private final EventCheckInAccess access = new EventCheckInAccess(roles, societies, users, memberships, events,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void authorized() {
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)).thenReturn(true);
        when(users.findById(owner)).thenReturn(Optional.of(executive));
        when(societies.findById(societyId)).thenReturn(Optional.of(society));
        when(memberships.findByUserIdAndSocietyId(owner, societyId)).thenReturn(Optional.of(member(
                MembershipStatus.ACTIVE, NOW.minusSeconds(60), NOW.plusSeconds(60))));
    }

    @Test
    void executiveAssignmentRequiresAnActiveAccountAndCurrentMembership() {
        assertThatCode(() -> access.authorize(owner, societyId)).doesNotThrowAnyException();
        executive.setStatus(UserStatus.SUSPENDED);
        denied();
        executive.setStatus(UserStatus.ACTIVE);
        for (Membership invalid : new Membership[] {
                member(MembershipStatus.REVOKED, NOW.minusSeconds(60), NOW.plusSeconds(60)),
                member(MembershipStatus.ACTIVE, NOW.minusSeconds(60), NOW),
                member(MembershipStatus.ACTIVE, NOW.plusSeconds(1), NOW.plusSeconds(60))}) {
            when(memberships.findByUserIdAndSocietyId(owner, societyId)).thenReturn(Optional.of(invalid));
            denied();
        }
        when(memberships.findByUserIdAndSocietyId(owner, societyId)).thenReturn(Optional.empty());
        denied();
    }

    @Test
    void executiveOfAnotherSocietyAndUnapprovedSocietiesHaveNoDoorAccess() {
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)).thenReturn(false);
        denied();
        when(roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, societyId)).thenReturn(true);
        when(societies.findById(societyId)).thenReturn(Optional.of(new Society("pending", "Pending", "", SocietyStatus.PENDING)));
        denied();
    }

    private Membership member(MembershipStatus status, Instant from, Instant until) {
        return new Membership(executive, society, status, from, until);
    }

    private void denied() {
        assertThatThrownBy(() -> access.authorize(owner, societyId)).isInstanceOf(AccessDeniedException.class);
    }
}
