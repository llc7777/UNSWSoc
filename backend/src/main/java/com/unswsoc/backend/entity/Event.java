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
@Table(name = "events", uniqueConstraints = @UniqueConstraint(name = "uk_event_slug", columnNames = "slug"))
@Check(constraints = "ends_at > starts_at")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Event {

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

	@Column(nullable = false, length = 200)
	private String location;

	@Column(name = "starts_at", nullable = false)
	private Instant startsAt;

	@Column(name = "ends_at", nullable = false)
	private Instant endsAt;

	@Column(nullable = false)
	private int capacity;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private EventEligibility eligibility;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private EventStatus status;

	// When an executive last edited or cancelled it; null until then
	@Column(name = "changed_at")
	private Instant changedAt;

	public Event(String slug, Society society, String title, String description, String location,
			Instant startsAt, Instant endsAt, int capacity, EventEligibility eligibility, EventStatus status) {
		this.slug = Objects.requireNonNull(slug, "slug is required");
		this.society = Objects.requireNonNull(society, "society is required");
		this.title = Objects.requireNonNull(title, "title is required");
		this.description = Objects.requireNonNull(description, "description is required");
		this.location = Objects.requireNonNull(location, "location is required");
		this.startsAt = Objects.requireNonNull(startsAt, "startsAt is required");
		this.endsAt = Objects.requireNonNull(endsAt, "endsAt is required");
		this.capacity = capacity;
		this.eligibility = Objects.requireNonNull(eligibility, "eligibility is required");
		this.status = Objects.requireNonNull(status, "status is required");
		if (slug.isBlank() || title.isBlank() || location.isBlank()) {
			throw new IllegalArgumentException("slug, title and location must not be blank");
		}
		validate();
	}

	/** An executive changed the event's details (H18CBANANA-21). */
	public void revise(String title, String location, Instant startsAt, Instant endsAt, int capacity,
			EventEligibility eligibility, Instant changedAt) {
		this.title = Objects.requireNonNull(title, "title is required");
		this.location = Objects.requireNonNull(location, "location is required");
		this.startsAt = Objects.requireNonNull(startsAt, "startsAt is required");
		this.endsAt = Objects.requireNonNull(endsAt, "endsAt is required");
		this.capacity = capacity;
		this.eligibility = Objects.requireNonNull(eligibility, "eligibility is required");
		this.changedAt = Objects.requireNonNull(changedAt, "changedAt is required");
		if (title.isBlank() || location.isBlank()) {
			throw new IllegalArgumentException("title and location must not be blank");
		}
		validate();
	}

	/** An executive called the event off. Registrations are kept, so registered students see it was cancelled. */
	public void cancel(Instant changedAt) {
		this.status = EventStatus.CANCELLED;
		this.changedAt = Objects.requireNonNull(changedAt, "changedAt is required");
	}

	@PrePersist
	@PreUpdate
	private void validate() {
		if (!endsAt.isAfter(startsAt)) {
			throw new IllegalArgumentException("endsAt must be after startsAt");
		}
		if (capacity < 1) {
			throw new IllegalArgumentException("capacity must be at least 1");
		}
	}
}
