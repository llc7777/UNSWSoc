package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.AttendanceRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.EntityGraph;

public interface AttendanceRecordRepository extends JpaRepository<AttendanceRecord, UUID> {

	Optional<AttendanceRecord> findByEventIdAndUserId(UUID eventId, UUID userId);

	List<AttendanceRecord> findAllByEventId(UUID eventId);

	List<AttendanceRecord> findAllByUserId(UUID userId);

	@EntityGraph(attributePaths = "user")
	List<AttendanceRecord> findAllByEventIdOrderByCheckedInAtDesc(UUID eventId);

	/** Check-ins verified with a credential only, latest first, for an attendance export. */
	@EntityGraph(attributePaths = "user")
	List<AttendanceRecord> findAllByEventIdAndVerificationResultIsNotNullOrderByCheckedInAtDesc(UUID eventId);
}
