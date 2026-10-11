package com.unswsoc.backend.membership;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipApplicationRepository extends JpaRepository<MembershipApplication, Long> {

	List<MembershipApplication> findBySocietyIdAndStatusOrderByAppliedAtAsc(Long societyId, ApplicationStatus status);

	Optional<MembershipApplication> findByIdAndSocietyId(Long id, Long societyId);
}
