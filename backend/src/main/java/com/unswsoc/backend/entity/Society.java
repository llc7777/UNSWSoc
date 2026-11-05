package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.CollectionTable;
import jakarta.persistence.ElementCollection;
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
import jakarta.persistence.OrderColumn;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "societies",
		uniqueConstraints = @UniqueConstraint(name = "uk_society_slug", columnNames = "slug"),
		indexes = @Index(name = "idx_society_status_name", columnList = "status, name"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Society {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, length = 100)
	private String slug;

	@Column(nullable = false, length = 150)
	private String name;

	@Column(nullable = false, length = 2000)
	private String description;

	@Enumerated(EnumType.STRING)
	@Column(length = 20)
	private SocietyCategory category;

	@ElementCollection
	@CollectionTable(name = "society_links", joinColumns = @JoinColumn(name = "society_id"))
	@OrderColumn(name = "position")
	@Getter(AccessLevel.NONE)
	private List<SocietyLink> links = new ArrayList<>();

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private SocietyStatus status;

	@Column(name = "renewal_enabled", nullable = false)
	private boolean renewalEnabled = true;

	@Column(name = "renewal_window_days", nullable = false)
	private int renewalWindowDays = 30;

	@Column(name = "renewal_approval_required", nullable = false)
	private boolean renewalApprovalRequired = true;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "requested_by_id")
	private User requestedBy;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "reviewed_by_id")
	private User reviewedBy;

	@Column(name = "rejection_reason", length = 500)
	private String rejectionReason;

	@Column(name = "suspension_reason", length = 500)
	private String suspensionReason;

	@Column(name = "suspended_at")
	private Instant suspendedAt;

	@Column(name = "created_at", nullable = false, updatable = false)
	private Instant createdAt;

	@Column(name = "updated_at", nullable = false)
	private Instant updatedAt;

	public Society(String slug, String name, String description, SocietyStatus status) {
		this.slug = Objects.requireNonNull(slug, "slug is required");
		this.name = Objects.requireNonNull(name, "name is required");
		this.description = Objects.requireNonNull(description, "description is required");
		this.status = Objects.requireNonNull(status, "status is required");
		if (slug.isBlank() || name.isBlank()) {
			throw new IllegalArgumentException("slug and name must not be blank");
		}
	}

	public Society(String slug, String name, String description, SocietyCategory category,
			SocietyStatus status) {
		this(slug, name, description, status);
		this.category = category;
	}

	public Society(String slug, String name, String description, User requestedBy) {
		this(slug, name, description, SocietyStatus.PENDING);
		this.requestedBy = Objects.requireNonNull(requestedBy, "requestedBy is required");
	}

	public void approve(User admin) {
		this.status = SocietyStatus.APPROVED;
		this.reviewedBy = Objects.requireNonNull(admin, "admin is required");
	}

	public void updateRenewalPolicy(boolean enabled, int windowDays, boolean approvalRequired) {
		if (windowDays < 1 || windowDays > 365) {
			throw new IllegalArgumentException("Renewal window must be between 1 and 365 days");
		}
		renewalEnabled = enabled;
		renewalWindowDays = windowDays;
		renewalApprovalRequired = approvalRequired;
	}

	public List<SocietyLink> getLinks() {
		return Collections.unmodifiableList(links);
	}

	public void updateProfile(String description, SocietyCategory category, List<SocietyLink> links) {
		this.description = Objects.requireNonNull(description, "description is required");
		this.category = category;
		this.links.clear();
		this.links.addAll(links);
		// Collection-only edits must also update the parent profile's timestamp.
		this.updatedAt = Instant.now();
	}

	public void reject(User admin, String reason) {
		this.status = SocietyStatus.REJECTED;
		this.reviewedBy = Objects.requireNonNull(admin, "admin is required");
		this.rejectionReason = Objects.requireNonNull(reason, "reason is required");
	}

	public void suspend(String reason, Instant at) {
		this.status = SocietyStatus.SUSPENDED;
		this.suspensionReason = Objects.requireNonNull(reason, "reason is required");
		this.suspendedAt = Objects.requireNonNull(at, "at is required");
	}

	public void reactivate() {
		this.status = SocietyStatus.APPROVED;
		this.suspensionReason = null;
		this.suspendedAt = null;
	}

	@PrePersist
	private void onCreate() {
		// Persistence metadata uses wall time; business rules use the shared service Clock.
		Instant now = Instant.now();
		createdAt = now;
		updatedAt = now;
	}

	@PreUpdate
	private void onUpdate() {
		updatedAt = Instant.now();
	}
}
