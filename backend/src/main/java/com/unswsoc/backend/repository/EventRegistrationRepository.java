package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.EventRegistration;
import com.unswsoc.backend.entity.EventRegistrationStatus;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface EventRegistrationRepository extends JpaRepository<EventRegistration, UUID> {

	Optional<EventRegistration> findByEventIdAndUserId(UUID eventId, UUID userId);

	List<EventRegistration> findAllByEventId(UUID eventId);

	List<EventRegistration> findAllByUserId(UUID userId);

	long countByEventIdAndStatus(UUID eventId, EventRegistrationStatus status);

	@EntityGraph(attributePaths = {"event", "event.society"})
	List<EventRegistration> findAllByUserIdAndStatus(UUID userId, EventRegistrationStatus status);
}
