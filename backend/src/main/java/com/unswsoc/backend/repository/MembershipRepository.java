package com.unswsoc.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {

	Optional<Membership> findByUserIdAndSocietyId(UUID userId, UUID societyId);

	List<Membership> findAllByUserId(UUID userId);

	// Locks the row, so two executives revoking the same member at once cannot both succeed
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@EntityGraph(attributePaths = "user")
	@Query("SELECT membership FROM Membership membership WHERE membership.id = :id AND membership.society.id = :societyId")
	Optional<Membership> findForUpdate(@Param("id") UUID id, @Param("societyId") UUID societyId);

	List<Membership> findAllBySocietyId(UUID societyId);

	@EntityGraph(attributePaths = "user")
	List<Membership> findAllBySocietyIdOrderByJoinedAtDesc(UUID societyId);

	// Loads each society with its membership, for a student's own list
	@EntityGraph(attributePaths = "society")
	List<Membership> findAllByUserIdOrderByJoinedAtDesc(UUID userId);

	// Marks every active membership whose expiry has passed as expired, in one statement (H18CBANANA-30)
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			UPDATE Membership membership
			SET membership.status = :expired
			WHERE membership.status = :active
			  AND membership.expiresAt IS NOT NULL
			  AND membership.expiresAt <= :now
			""")
	int expireOverdue(@Param("active") MembershipStatus active, @Param("expired") MembershipStatus expired,
			@Param("now") Instant now);
}
