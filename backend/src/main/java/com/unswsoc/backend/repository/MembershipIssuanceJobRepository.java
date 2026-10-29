package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.MembershipIssuanceJob;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipIssuanceJobRepository extends JpaRepository<MembershipIssuanceJob, UUID> {

	Optional<MembershipIssuanceJob> findByApplicationId(UUID applicationId);

	List<MembershipIssuanceJob> findAllByMembershipIdOrderByQueuedAtAsc(UUID membershipId);
}
