package com.unswsoc.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.MembershipTerm;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipTermRepository extends JpaRepository<MembershipTerm, UUID> {

	// The membership's term that hasn't ended early, if any (there is at most one).
	Optional<MembershipTerm> findByMembershipIdAndEndedAtIsNull(UUID membershipId);

	List<MembershipTerm> findAllByMembershipIdOrderByStartedAtAsc(UUID membershipId);

	// Terms that made someone a member of the society at that instant.
	@Query("""
			select term from MembershipTerm term
			where term.society.id = :society and term.startedAt <= :at
			and (term.expiresAt is null or term.expiresAt > :at)
			and (term.endedAt is null or term.endedAt > :at)
			""")
	List<MembershipTerm> findCovering(@Param("society") UUID society, @Param("at") Instant at);
}
