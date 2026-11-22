package com.unswsoc.backend.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyCategory;
import com.unswsoc.backend.entity.SocietyStatus;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface SocietyRepository extends JpaRepository<Society, UUID> {

	Optional<Society> findBySlug(String slug);

	/** Locks the row, so changes to the same society (its executives, its review) happen one at a time. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Society> findLockedById(UUID id);

	/**
	 * A shared lock: votes and ballots in the society can go ahead together, but a suspension waits for them to
	 * finish, and they wait for a suspension in progress, so none of them acts on a status that is changing.
	 */
	@Lock(LockModeType.PESSIMISTIC_READ)
	@Query("SELECT s FROM Society s WHERE s.id = :id")
	Optional<Society> findSharedById(@Param("id") UUID id);

	// Serialize complete profile replacements before loading the ordered links collection.
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	@Query("SELECT s FROM Society s WHERE s.id = :id")
	Optional<Society> findByIdForProfileUpdate(@Param("id") UUID id);

	boolean existsBySlug(String slug);

	boolean existsByNameIgnoreCase(String name);

	List<Society> findAllByRequestedByIdOrderByCreatedAtDesc(UUID requestedById);

	List<Society> findAllByStatusOrderByCreatedAtAsc(SocietyStatus status);

	List<Society> findAllByStatusInOrderByNameAsc(Collection<SocietyStatus> statuses);

	// An empty search matches every name; a null category means all categories.
	@Query("""
			SELECT s FROM Society s
			WHERE s.status = :status
			AND (:category IS NULL OR s.category = :category)
			AND LOWER(s.name) LIKE LOWER(CONCAT('%', :search, '%'))
			""")
	Page<Society> search(@Param("status") SocietyStatus status,
			@Param("category") SocietyCategory category,
			@Param("search") String search,
			Pageable pageable);
}
