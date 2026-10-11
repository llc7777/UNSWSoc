package com.unswsoc.backend.membership;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;

/**
 * A student's request to join a society, decided once by one of its executives.
 * The applicant's display name is copied in at apply time until users (H18CBANANA-2) can be joined.
 */
@Entity
@Table(name = "membership_applications")
public class MembershipApplication {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "society_id", nullable = false)
	private Long societyId;

	@Column(name = "applicant_id", nullable = false)
	private Long applicantId;

	@Column(name = "applicant_display_name", nullable = false)
	private String applicantDisplayName;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private ApplicationStatus status = ApplicationStatus.PENDING;

	@Column(name = "applied_at", nullable = false)
	private Instant appliedAt;

	@Column(name = "decided_at")
	private Instant decidedAt;

	@Column(name = "decided_by")
	private Long decidedBy;

	/** Stops two executives deciding the same application at once. */
	@Version
	private long version;

	protected MembershipApplication() {}

	public MembershipApplication(Long societyId, Long applicantId, String applicantDisplayName, Instant appliedAt) {
		this.societyId = societyId;
		this.applicantId = applicantId;
		this.applicantDisplayName = applicantDisplayName;
		this.appliedAt = appliedAt;
	}

	void decide(ApplicationStatus decision, Long executiveId, Instant at) {
		this.status = decision;
		this.decidedBy = executiveId;
		this.decidedAt = at;
	}

	public Long getId() {
		return id;
	}

	public Long getSocietyId() {
		return societyId;
	}

	public Long getApplicantId() {
		return applicantId;
	}

	public String getApplicantDisplayName() {
		return applicantDisplayName;
	}

	public ApplicationStatus getStatus() {
		return status;
	}

	public Instant getAppliedAt() {
		return appliedAt;
	}

	public Instant getDecidedAt() {
		return decidedAt;
	}

	public Long getDecidedBy() {
		return decidedBy;
	}
}
