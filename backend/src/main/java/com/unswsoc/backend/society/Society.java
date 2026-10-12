package com.unswsoc.backend.society;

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

@Entity
@Table(name = "societies")
public class Society {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(nullable = false, unique = true, length = 100)
	private String name;

	@Column(nullable = false, length = 1000)
	private String description;

	@Column(nullable = false, length = 50)
	private String category;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private SocietyStatus status = SocietyStatus.PENDING;

	@Column(name = "requested_by", nullable = false)
	private Long requestedBy;

	@Column(name = "requested_at", nullable = false)
	private Instant requestedAt;

	@Column(name = "decided_by")
	private Long decidedBy;

	@Column(name = "decided_at")
	private Instant decidedAt;

	@Column(name = "rejection_reason", length = 500)
	private String rejectionReason;

	@Version
	private long version;

	protected Society() {}

	public Society(String name, String description, String category, Long requestedBy, Instant requestedAt) {
		this.name = name;
		this.description = description;
		this.category = category;
		this.requestedBy = requestedBy;
		this.requestedAt = requestedAt;
	}

	void approve(Long adminId, Instant at) {
		this.status = SocietyStatus.ACTIVE;
		this.decidedBy = adminId;
		this.decidedAt = at;
	}

	void reject(Long adminId, Instant at, String reason) {
		this.status = SocietyStatus.REJECTED;
		this.decidedBy = adminId;
		this.decidedAt = at;
		this.rejectionReason = reason;
	}

	public Long getId() {
		return id;
	}

	public String getName() {
		return name;
	}

	public String getDescription() {
		return description;
	}

	public String getCategory() {
		return category;
	}

	public SocietyStatus getStatus() {
		return status;
	}

	public Long getRequestedBy() {
		return requestedBy;
	}

	public Instant getRequestedAt() {
		return requestedAt;
	}

	public Long getDecidedBy() {
		return decidedBy;
	}

	public Instant getDecidedAt() {
		return decidedAt;
	}

	public String getRejectionReason() {
		return rejectionReason;
	}
}
