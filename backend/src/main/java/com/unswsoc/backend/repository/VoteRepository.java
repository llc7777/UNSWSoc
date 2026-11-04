package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Vote;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface VoteRepository extends JpaRepository<Vote, UUID> {

	Optional<Vote> findBySlug(String slug);

	List<Vote> findAllBySocietyId(UUID societyId);

	List<Vote> findAllBySocietyIdOrderByOpensAtDesc(UUID societyId);

	boolean existsBySlug(String slug);

	/** Locks the row, so an edit and the first ballot can't both go through at once (H18CBANANA-27 should lock it too). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Vote> findByIdAndSocietyId(UUID id, UUID societyId);
}
