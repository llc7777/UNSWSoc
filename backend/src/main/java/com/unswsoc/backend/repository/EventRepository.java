package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Event;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface EventRepository extends JpaRepository<Event, UUID> {

	Optional<Event> findBySlug(String slug);

	List<Event> findAllBySocietyId(UUID societyId);

	List<Event> findAllBySocietyIdOrderByStartsAtAsc(UUID societyId);

	List<Event> findAllBySocietyIdOrderByStartsAtDesc(UUID societyId);

	boolean existsBySlug(String slug);

	/**
	 * Locks the row, so an edit, a cancel and a registration can't interleave. Check-in (H18CBANANA-23) locks the
	 * same row through findLockedById, so it waits for them too.
	 */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Event> findByIdAndSocietyId(UUID id, UUID societyId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Event> findLockedById(UUID id);
}
