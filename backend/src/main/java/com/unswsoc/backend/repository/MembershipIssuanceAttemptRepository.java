package com.unswsoc.backend.repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import com.unswsoc.backend.entity.MembershipIssuanceAttempt;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipIssuanceAttemptRepository extends JpaRepository<MembershipIssuanceAttempt, UUID> {
	Optional<MembershipIssuanceAttempt> findFirstByJobIdOrderByAttemptNumberDesc(UUID jobId);

	/** Only persisted provider-confirmed receipts for this exact membership term may seed renewal. */
	@Query("""
			select attempt from MembershipIssuanceAttempt attempt, MembershipIssuanceJob job
			where attempt.jobId = job.id and job.membership.id = :membershipId
			and attempt.credentialReference = :reference
			and attempt.sourceJoinedAt = :joinedAt and attempt.sourceExpiresAt = :expiresAt
			and attempt.state = 'ISSUED' and attempt.simulated = false
			and attempt.issuanceId is not null and attempt.issuedAt is not null
			""")
	List<MembershipIssuanceAttempt> findConfirmedInitialIssuances(@Param("membershipId") UUID membershipId,
			@Param("reference") UUID reference, @Param("joinedAt") Instant joinedAt,
			@Param("expiresAt") Instant expiresAt);
}
