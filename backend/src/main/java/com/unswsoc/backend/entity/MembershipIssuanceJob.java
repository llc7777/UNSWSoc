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

/** Durable approval intent, not a credential or a wallet offer. The ID is the future operation ID. */
@Entity
@Table(name = "membership_issuance_jobs", uniqueConstraints = @UniqueConstraint(
		name = "uk_issuance_job_application", columnNames = "application_id"),
		indexes = @Index(name = "idx_issuance_job_waiting", columnList = "status, queued_at"))
@Check(constraints = "valid_until > valid_from AND queued_at >= valid_from AND queued_at < valid_until")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MembershipIssuanceJob {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "application_id", nullable = false)
	private MembershipApplication application;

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
		this.membership = Objects.requireNonNull(membership, "membership is required");
		this.queuedAt = Objects.requireNonNull(queuedAt, "queuedAt is required");
		if (application.getStatus() != ApplicationStatus.APPROVED || membership.getStatus() != MembershipStatus.ACTIVE
				|| !application.getApplicant().getId().equals(membership.getUser().getId())
				|| !application.getSociety().getId().equals(membership.getSociety().getId())) {
			throw new IllegalArgumentException("Issuance requires the approved applicant's matching active membership");
		}
		this.validFrom = membership.getJoinedAt();
		this.validUntil = Objects.requireNonNull(membership.getExpiresAt(), "membership expiry is required");
		if (queuedAt.isBefore(validFrom) || !queuedAt.isBefore(validUntil)) {
			throw new IllegalArgumentException("Issuance requires a currently valid membership term");
		}
		this.status = MembershipIssuanceJobStatus.WAITING_FOR_HOLDER;
	}
}
