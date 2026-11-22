package com.unswsoc.backend.renewal;

import jakarta.persistence.LockModeType;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRenewalRepository extends JpaRepository<MembershipRenewal, UUID> {
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<MembershipRenewal> findLockedById(UUID id);

    @Query("SELECT renewal FROM MembershipRenewal renewal WHERE renewal.membership.id = :membership "
            + "ORDER BY renewal.requestedAt DESC, renewal.id DESC")
    List<MembershipRenewal> findAllByMembershipIdOrderByRequestedAtDesc(@Param("membership") UUID membershipId);

    List<MembershipRenewal> findAllByMembershipUserIdOrderByRequestedAtDesc(UUID userId);

    List<MembershipRenewal> findAllByMembershipSocietyIdAndStatusOrderByRequestedAtAsc(UUID societyId, RenewalStatus status);
}
