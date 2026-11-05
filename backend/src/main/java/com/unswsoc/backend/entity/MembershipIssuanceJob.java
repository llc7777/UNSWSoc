package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

/** Durable approval intent, not a credential or a wallet offer. Each outgoing attempt has its own operation ID. */
@Entity
@Table(name = "membership_issuance_jobs", uniqueConstraints = {
		@UniqueConstraint(name = "uk_issuance_job_application", columnNames = "application_id"),
		@UniqueConstraint(name = "uk_issuance_job_society_approval", columnNames = "society_approval_id")},
		indexes = @Index(name = "idx_issuance_job_waiting", columnList = "status, queued_at"))
@Check(constraints = "valid_until > valid_from AND queued_at >= valid_from AND queued_at < valid_until "
		+ "AND ((application_id IS NOT NULL AND society_approval_id IS NULL) "
		+ "OR (application_id IS NULL AND society_approval_id IS NOT NULL))")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MembershipIssuanceJob {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "application_id")
	private MembershipApplication application;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "society_approval_id")
	private Society societyApproval;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "membership_id", nullable = false)
	private Membership membership;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 32)
	private MembershipIssuanceJobStatus status;

	@Column(name = "queued_at", nullable = false)
	private Instant queuedAt;

	@Column(name = "valid_from", nullable = false)
	private Instant validFrom;

	@Column(name = "valid_until", nullable = false)
	private Instant validUntil;

	public MembershipIssuanceJob(MembershipApplication application, Membership membership, Instant queuedAt) {
		this.application = Objects.requireNonNull(application, "application is required");
		Objects.requireNonNull(membership, "membership is required");
		if (application.getStatus() != ApplicationStatus.APPROVED
				|| !application.getApplicant().getId().equals(membership.getUser().getId())
				|| !application.getSociety().getId().equals(membership.getSociety().getId())) {
			throw new IllegalArgumentException("Issuance requires the approved applicant's matching active membership");
		}
		initializeMembership(membership, queuedAt);
	}

	/** A founder's membership is authorized by the admin's society approval, without an application. */
	public static MembershipIssuanceJob forSocietyApproval(Society society, Membership membership, Instant queuedAt) {
		Objects.requireNonNull(society, "society approval is required");
		Objects.requireNonNull(membership, "membership is required");
		if (society.getStatus() != SocietyStatus.APPROVED || society.getReviewedBy() == null
				|| society.getRequestedBy() == null
				|| !society.getRequestedBy().getId().equals(membership.getUser().getId())
				|| !society.getId().equals(membership.getSociety().getId())) {
			throw new IllegalArgumentException("Issuance requires the approved society requester's matching membership");
		}
		MembershipIssuanceJob job = new MembershipIssuanceJob();
		job.societyApproval = society;
		job.initializeMembership(membership, queuedAt);
		return job;
	}

	private void initializeMembership(Membership membership, Instant queuedAt) {
		this.membership = membership;
		this.queuedAt = Objects.requireNonNull(queuedAt, "queuedAt is required");
		if (membership.getStatus() != MembershipStatus.ACTIVE) {
			throw new IllegalArgumentException("Issuance requires an active membership");
		}
		this.validFrom = membership.getJoinedAt();
		this.validUntil = Objects.requireNonNull(membership.getExpiresAt(), "membership expiry is required");
		if (queuedAt.isBefore(validFrom) || !queuedAt.isBefore(validUntil)) {
			throw new IllegalArgumentException("Issuance requires a currently valid membership term");
		}
		this.status = MembershipIssuanceJobStatus.WAITING_FOR_HOLDER;
	}
}
