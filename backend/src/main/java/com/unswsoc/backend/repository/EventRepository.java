package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Event;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventRepository extends JpaRepository<Event, UUID> {

	Optional<Event> findBySlug(String slug);

	List<Event> findAllBySocietyId(UUID societyId);

	List<Event> findAllBySocietyIdOrderByStartsAtAsc(UUID societyId);

	boolean existsBySlug(String slug);
}
