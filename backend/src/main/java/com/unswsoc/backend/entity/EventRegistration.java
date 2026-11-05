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
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "event_registrations", uniqueConstraints = @UniqueConstraint(
		name = "uk_event_registration_event_user", columnNames = {"event_id", "user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class EventRegistration {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "event_id", nullable = false)
	private Event event;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private EventRegistrationStatus status;

	@Column(name = "registered_at", nullable = false)
	private Instant registeredAt;

	public EventRegistration(User user, Event event, EventRegistrationStatus status, Instant registeredAt) {
		this.user = Objects.requireNonNull(user, "user is required");
		this.event = Objects.requireNonNull(event, "event is required");
		this.status = Objects.requireNonNull(status, "status is required");
		this.registeredAt = Objects.requireNonNull(registeredAt, "registeredAt is required");
	}

	/** A student who had dropped out registers again (H18CBANANA-22). One row per student and event. */
	/** The student drops out, which frees their place. The row stays, so they can register again later. */
	public void cancel() {
		this.status = EventRegistrationStatus.CANCELLED;
	}

	public void registerAgain(Instant registeredAt) {
		this.status = EventRegistrationStatus.REGISTERED;
		this.registeredAt = Objects.requireNonNull(registeredAt, "registeredAt is required");
	}
}
