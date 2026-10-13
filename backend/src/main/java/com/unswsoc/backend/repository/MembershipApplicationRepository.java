package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.MembershipApplication;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipApplicationRepository extends JpaRepository<MembershipApplication, UUID> {

	Optional<MembershipApplication> findByApplicantIdAndSocietyId(UUID applicantId, UUID societyId);

	List<MembershipApplication> findAllByApplicantId(UUID applicantId);

	List<MembershipApplication> findAllBySocietyId(UUID societyId);
}
