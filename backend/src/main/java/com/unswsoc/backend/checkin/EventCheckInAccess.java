package com.unswsoc.backend.checkin;

import com.unswsoc.backend.entity.Event;
import com.unswsoc.backend.entity.EventStatus;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.EventRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.proof.MembershipProofProperties;
import java.time.Clock;
import java.time.Instant;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

@Component
public class EventCheckInAccess {
    private final RoleAssignmentRepository roles;
    private final SocietyRepository societies;
    private final UserRepository users;
    private final MembershipRepository memberships;
    private final EventRepository events;
    private final Clock clock;

    public EventCheckInAccess(RoleAssignmentRepository roles, SocietyRepository societies, UserRepository users,
            MembershipRepository memberships, EventRepository events, Clock clock) {
        this.roles = roles;
        this.societies = societies;
        this.users = users;
        this.memberships = memberships;
        this.events = events;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public void authorize(UUID owner, UUID society) {
        if (owner == null || !roles.existsByUserIdAndRoleNameAndSocietyId(owner, RoleName.EXECUTIVE, society)
                || users.findById(owner).map(user -> user.getStatus() != UserStatus.ACTIVE).orElse(true)
                || societies.findById(society).map(value -> value.getStatus() != SocietyStatus.APPROVED).orElse(true)
                || memberships.findByUserIdAndSocietyId(owner, society)
                        .map(member -> !current(member, clock.instant())).orElse(true)) {
            throw new AccessDeniedException("Only current executives of this approved society can check in attendees");
        }
    }

    @Transactional(readOnly = true)
    public Event event(UUID society, UUID event) {
        return events.findById(event).filter(value -> society.equals(value.getSociety().getId()))
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Event not found"));
    }

    public static boolean running(Event event, Instant now) {
        return event.getStatus() == EventStatus.PUBLISHED && !now.isBefore(event.getStartsAt())
                && now.isBefore(event.getEndsAt());
    }

    public static boolean current(Membership membership, Instant now) {
        return membership.getStatus() == MembershipStatus.ACTIVE && !membership.getJoinedAt().isAfter(now)
                && (membership.getExpiresAt() == null || membership.getExpiresAt().isAfter(now));
    }

    public static String binding(MembershipProofProperties config, UUID society, UUID event) {
        return config.fingerprint() + ":" + society + ":" + event;
    }
}
