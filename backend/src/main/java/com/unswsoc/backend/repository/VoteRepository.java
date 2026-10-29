package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Vote;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoteRepository extends JpaRepository<Vote, UUID> {

	Optional<Vote> findBySlug(String slug);

	List<Vote> findAllBySocietyId(UUID societyId);

	List<Vote> findAllBySocietyIdOrderByOpensAtDesc(UUID societyId);

	boolean existsBySlug(String slug);
}
