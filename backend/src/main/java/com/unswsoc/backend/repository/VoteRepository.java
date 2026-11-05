package com.unswsoc.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface VoteRepository extends JpaRepository<Vote, UUID> {

	Optional<Vote> findBySlug(String slug);

	List<Vote> findAllBySocietyId(UUID societyId);

	List<Vote> findAllBySocietyIdOrderByOpensAtDesc(UUID societyId);

	boolean existsBySlug(String slug);

	/** Locks the row, so an edit and the first ballot can't both go through at once (H18CBANANA-27 should lock it too). */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Vote> findByIdAndSocietyId(UUID id, UUID societyId);

	/** Closed votes (by status or close time) whose eligible-voter count hasn't been saved yet (H18CBANANA-28). */
	@Query("""
			SELECT vote FROM Vote vote
			WHERE vote.eligibleVoters IS NULL AND vote.eligibleCountUnknown = false
			AND (vote.status = :closed OR (vote.status = :open AND vote.closesAt <= :now))
			""")
	List<Vote> findClosedWithoutEligibleCount(@Param("open") VoteStatus open, @Param("closed") VoteStatus closed,
			@Param("now") Instant now);

	/** Saves once for the observed window; an edit that reopens the vote invalidates an in-flight count. */
	@Modifying(flushAutomatically = true, clearAutomatically = true)
	@Query("""
			UPDATE Vote vote SET vote.eligibleVoters = :count, vote.eligibleCountedAt = :at
			WHERE vote.id = :id AND vote.eligibleVoters IS NULL AND vote.eligibleCountUnknown = false
			AND vote.status = :status AND vote.closesAt = :closesAt AND vote.eligibilityCutoff = :cutoff
			""")
	int recordEligibleCount(@Param("id") UUID id, @Param("count") int count, @Param("at") Instant at,
			@Param("status") VoteStatus status, @Param("closesAt") Instant closesAt, @Param("cutoff") Instant cutoff);
}
