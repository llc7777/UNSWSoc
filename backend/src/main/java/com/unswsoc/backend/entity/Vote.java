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
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Check;

@Entity
@Table(name = "votes", uniqueConstraints = @UniqueConstraint(name = "uk_vote_slug", columnNames = "slug"))
@Check(constraints = "closes_at > opens_at")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Vote {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(nullable = false, length = 100)
	private String slug;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "society_id", nullable = false)
	private Society society;

	@Column(nullable = false, length = 150)
	private String title;

	@Column(nullable = false, length = 2000)
	private String description;

	@Column(name = "opens_at", nullable = false)
	private Instant opensAt;

	@Column(name = "closes_at", nullable = false)
	private Instant closesAt;

	@Column(name = "eligibility_cutoff", nullable = false)
	private Instant eligibilityCutoff;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private VoteStatus status;

	// Saved once the vote has closed, with when it was counted, so later membership changes can't move its
	// turnout (H18CBANANA-28). Only ever set through VoteRepository.recordEligibleCount, which writes it once.
	@Column(name = "eligible_voters")
	private Integer eligibleVoters;

	@Column(name = "eligible_counted_at")
	private Instant eligibleCountedAt;

	// Closed before counts were saved: turnout stays unknown rather than rebuilt from today's memberships
	@Column(name = "eligible_count_unknown", nullable = false)
	private boolean eligibleCountUnknown;

	public Vote(String slug, Society society, String title, String description,
			Instant opensAt, Instant closesAt, Instant eligibilityCutoff, VoteStatus status) {
		this.slug = Objects.requireNonNull(slug, "slug is required");
		this.society = Objects.requireNonNull(society, "society is required");
		this.title = Objects.requireNonNull(title, "title is required");
		this.description = Objects.requireNonNull(description, "description is required");
		this.opensAt = Objects.requireNonNull(opensAt, "opensAt is required");
		this.closesAt = Objects.requireNonNull(closesAt, "closesAt is required");
		this.eligibilityCutoff = Objects.requireNonNull(eligibilityCutoff, "eligibilityCutoff is required");
		this.status = Objects.requireNonNull(status, "status is required");
		if (slug.isBlank() || title.isBlank()) {
			throw new IllegalArgumentException("slug and title must not be blank");
		}
		validateDates();
	}

	public void revise(String title, String description, Instant opensAt, Instant closesAt, Instant eligibilityCutoff) {
		// A new close time or cut-off changes who could vote, so any saved count no longer applies
		if (!this.closesAt.equals(closesAt) || !this.eligibilityCutoff.equals(eligibilityCutoff)) {
			this.eligibleVoters = null;
			this.eligibleCountedAt = null;
			this.eligibleCountUnknown = false;
		}
		this.title = Objects.requireNonNull(title, "title is required");
		this.description = Objects.requireNonNull(description, "description is required");
		this.opensAt = Objects.requireNonNull(opensAt, "opensAt is required");
		this.closesAt = Objects.requireNonNull(closesAt, "closesAt is required");
		this.eligibilityCutoff = Objects.requireNonNull(eligibilityCutoff, "eligibilityCutoff is required");
		if (title.isBlank()) {
			throw new IllegalArgumentException("title must not be blank");
		}
		validateDates();
	}

	@PrePersist
	@PreUpdate
	private void validateDates() {
		if (!closesAt.isAfter(opensAt)) {
			throw new IllegalArgumentException("closesAt must be after opensAt");
		}
		if (eligibilityCutoff.isAfter(opensAt)) {
			throw new IllegalArgumentException("eligibilityCutoff must not be after opensAt");
		}
	}
}
