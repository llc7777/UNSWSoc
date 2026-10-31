package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.MembershipIssuanceJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

public interface MembershipIssuanceJobRepository extends JpaRepository<MembershipIssuanceJob, UUID> {

	Optional<MembershipIssuanceJob> findByApplicationId(UUID applicationId);

	List<MembershipIssuanceJob> findAllByMembershipIdOrderByQueuedAtAsc(UUID membershipId);

	/** One statement observes the saved intent and the current membership/account/society together. */
	@Query("""
			select new com.unswsoc.backend.repository.MembershipIssuanceEligibilitySnapshot(
			    job.status, application.status,
			    case when application.applicant.id = membership.user.id
			        and application.society.id = membership.society.id then true else false end,
			    membership.status, holder.status, society.status,
			    job.validFrom, job.validUntil, membership.joinedAt, membership.expiresAt)
			from MembershipIssuanceJob job
			join job.application application
			join job.membership membership
			join membership.user holder
			join membership.society society
			where job.id = :jobId
			""")
	Optional<MembershipIssuanceEligibilitySnapshot> findEligibilitySnapshot(@Param("jobId") UUID jobId);
}
