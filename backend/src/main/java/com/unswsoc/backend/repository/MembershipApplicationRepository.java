package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.MembershipApplication;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;

public interface MembershipApplicationRepository extends JpaRepository<MembershipApplication, UUID> {

	Optional<MembershipApplication> findFirstByApplicantIdAndSocietyIdOrderByAppliedAtAsc(UUID applicantId,
			UUID societyId);

	boolean existsByApplicantIdAndSocietyIdAndStatus(UUID applicantId, UUID societyId, ApplicationStatus status);

	List<MembershipApplication> findAllByApplicantId(UUID applicantId);

	List<MembershipApplication> findAllBySocietyId(UUID societyId);

	long countBySocietyIdAndStatus(UUID societyId, ApplicationStatus status);

	@EntityGraph(attributePaths = "applicant")
	List<MembershipApplication> findAllBySocietyIdAndStatusOrderByAppliedAtAsc(UUID societyId, ApplicationStatus status);

	/** Locks the row, so two executives deciding the same application at once are decided one at a time. */
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<MembershipApplication> findByIdAndSocietyId(UUID id, UUID societyId);
}
