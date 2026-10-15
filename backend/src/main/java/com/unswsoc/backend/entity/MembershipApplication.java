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
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.Index;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

@Entity
// Only one PENDING application per (student, society) but reviewed ones don't block re-applying.
// Parentheses force Hibernate to generate a real index, so the WHERE clause is kept.
@Table(name = "membership_applications", indexes = @Index(name = "uk_application_pending",
		columnList = "applicant_id, (society_id)", unique = true, options = "WHERE status = 'PENDING'"))
@Check(constraints = "(status = 'PENDING' AND reviewed_at IS NULL AND reviewed_by_id IS NULL) "
		+ "OR (status IN ('APPROVED', 'REJECTED') AND reviewed_at IS NOT NULL "
		+ "AND reviewed_by_id IS NOT NULL AND reviewed_at >= applied_at)")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MembershipApplication {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "applicant_id", nullable = false)
	private User applicant;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "society_id", nullable = false)
	private Society society;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private ApplicationStatus status;

	@Column(name = "applied_at", nullable = false)
	private Instant appliedAt;

	@Column(name = "reviewed_at")
	private Instant reviewedAt;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "reviewed_by_id")
	private User reviewedBy;

	public MembershipApplication(User applicant, Society society, ApplicationStatus status,
			Instant appliedAt, Instant reviewedAt, User reviewedBy) {
		this.applicant = Objects.requireNonNull(applicant, "applicant is required");
		this.society = Objects.requireNonNull(society, "society is required");
		this.status = Objects.requireNonNull(status, "status is required");
		this.appliedAt = Objects.requireNonNull(appliedAt, "appliedAt is required");
		this.reviewedAt = reviewedAt;
		this.reviewedBy = reviewedBy;
		validateReview();
	}

	/** An executive approves the pending application. The review checks run again on save. */
	public void approve(User reviewer, Instant at) {
		review(ApplicationStatus.APPROVED, reviewer, at);
	}

	/** An executive rejects the pending application. */
	public void reject(User reviewer, Instant at) {
		review(ApplicationStatus.REJECTED, reviewer, at);
	}

	private void review(ApplicationStatus decision, User reviewer, Instant at) {
		this.status = decision;
		this.reviewedBy = Objects.requireNonNull(reviewer, "reviewer is required");
		this.reviewedAt = Objects.requireNonNull(at, "reviewedAt is required");
	}

	@PrePersist
	@PreUpdate
	private void validateReview() {
		if (status == ApplicationStatus.PENDING) {
			if (reviewedAt != null || reviewedBy != null) {
				throw new IllegalArgumentException("Pending applications cannot have a review");
			}
		} else if (reviewedAt == null || reviewedBy == null || reviewedAt.isBefore(appliedAt)) {
			throw new IllegalArgumentException("Reviewed applications require a reviewer and a valid review time");
		}
	}
}
