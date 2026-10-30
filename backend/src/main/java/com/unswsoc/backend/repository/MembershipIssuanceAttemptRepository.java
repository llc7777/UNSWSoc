package com.unswsoc.backend.repository;

import java.util.Optional;
import java.util.UUID;
import com.unswsoc.backend.entity.MembershipIssuanceAttempt;
import org.springframework.data.jpa.repository.JpaRepository;

public interface MembershipIssuanceAttemptRepository extends JpaRepository<MembershipIssuanceAttempt, UUID> {
	Optional<MembershipIssuanceAttempt> findFirstByJobIdOrderByAttemptNumberDesc(UUID jobId);
}
