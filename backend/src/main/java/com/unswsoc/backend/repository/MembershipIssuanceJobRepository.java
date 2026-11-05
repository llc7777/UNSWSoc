package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.MembershipIssuanceJob;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.data.jpa.repository.Lock;
import jakarta.persistence.LockModeType;

public interface MembershipIssuanceJobRepository extends JpaRepository<MembershipIssuanceJob, UUID> {
	@Lock(LockModeType.PESSIMISTIC_WRITE)
	Optional<MembershipIssuanceJob> findLockedById(UUID id);

	List<MembershipIssuanceJob> findAllByMembershipUserIdOrderByQueuedAtDesc(UUID userId);

	Optional<MembershipIssuanceJob> findByApplicationId(UUID applicationId);

	Optional<MembershipIssuanceJob> findBySocietyApprovalId(UUID societyId);

	List<MembershipIssuanceJob> findAllByMembershipIdOrderByQueuedAtAsc(UUID membershipId);

	/** One statement observes the saved intent and the current membership/account/society together. */
	@Query("""
			select new com.unswsoc.backend.repository.MembershipIssuanceEligibilitySnapshot(
			    job.status,
			    case when application.status = com.unswsoc.backend.entity.ApplicationStatus.APPROVED
			        or (approval.status = com.unswsoc.backend.entity.SocietyStatus.APPROVED
			            and approval.reviewedBy.id is not null) then true else false end,
			    case when (application.applicant.id = membership.user.id
			        and application.society.id = membership.society.id)
			        or (approval.requestedBy.id = membership.user.id
			            and approval.id = membership.society.id) then true else false end,
			    membership.status, holder.status, society.status,
			    job.validFrom, job.validUntil, membership.joinedAt, membership.expiresAt)
			from MembershipIssuanceJob job
			left join job.application application
			left join job.societyApproval approval
			join job.membership membership
			join membership.user holder
			join membership.society society
			where job.id = :jobId
			""")
	Optional<MembershipIssuanceEligibilitySnapshot> findEligibilitySnapshot(@Param("jobId") UUID jobId);
}
