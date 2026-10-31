package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipRepository extends JpaRepository<Membership, UUID> {

	Optional<Membership> findByUserIdAndSocietyId(UUID userId, UUID societyId);

	List<Membership> findAllByUserId(UUID userId);

	List<Membership> findAllBySocietyId(UUID societyId);

	@EntityGraph(attributePaths = "user")
	List<Membership> findAllBySocietyIdOrderByJoinedAtDesc(UUID societyId);

	// Loads each society with its membership, for a student's own list
	@EntityGraph(attributePaths = "society")
	List<Membership> findAllByUserIdOrderByJoinedAtDesc(UUID userId);
}
