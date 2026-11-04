package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Event;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface EventRepository extends JpaRepository<Event, UUID> {

	Optional<Event> findBySlug(String slug);

	List<Event> findAllBySocietyId(UUID societyId);

	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<Event> findLockedById(UUID id);

	List<Event> findAllBySocietyIdOrderByStartsAtDesc(UUID societyId);
}
