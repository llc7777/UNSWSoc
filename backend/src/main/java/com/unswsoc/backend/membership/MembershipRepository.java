package com.unswsoc.backend.membership;

import java.time.Instant;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRepository extends JpaRepository<Membership, Long> {

	Optional<Membership> findBySocietyIdAndUserId(Long societyId, Long userId);

	boolean existsBySocietyIdAndUserIdAndRoleAndExpiresAtAfter(
			Long societyId, Long userId, MembershipRole role, Instant now);
}
