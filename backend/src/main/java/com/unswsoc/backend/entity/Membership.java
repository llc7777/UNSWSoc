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
@Table(name = "memberships", uniqueConstraints = @UniqueConstraint(
		name = "uk_membership_user_society", columnNames = {"user_id", "society_id"}))
@Check(constraints = "expires_at IS NULL OR expires_at > joined_at")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Membership {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "society_id", nullable = false)
	private Society society;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 20)
	private MembershipStatus status;

	@Column(name = "joined_at", nullable = false)
	private Instant joinedAt;

	@Column(name = "expires_at")
	private Instant expiresAt;

	public Membership(User user, Society society, MembershipStatus status, Instant joinedAt, Instant expiresAt) {
		this.user = Objects.requireNonNull(user, "user is required");
		this.society = Objects.requireNonNull(society, "society is required");
		this.status = Objects.requireNonNull(status, "status is required");
		this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt is required");
		this.expiresAt = expiresAt;
		validateDates();
	}

	/** Starts a new active term on the existing row, since each user has one row per society. */
	public void renew(Instant joinedAt, Instant expiresAt) {
		this.status = MembershipStatus.ACTIVE;
		this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt is required");
		this.expiresAt = expiresAt;
		validateDates();
	}

	/** The status as of {@code now}: an active membership whose expiry has passed counts as expired. */
	public MembershipStatus statusAt(Instant now) {
		if (status == MembershipStatus.ACTIVE && expiresAt != null && !expiresAt.isAfter(now)) {
			return MembershipStatus.EXPIRED;
		}
		return status;
	}

	/**
	 * Whether this membership counts as a current member at {@code now}. Stored ACTIVE isn't enough until the
	 * expiry job runs: the term must have started (inclusive) and not yet ended (exclusive).
	 */
	public boolean isCurrentAt(Instant now) {
		return statusAt(now) == MembershipStatus.ACTIVE && !joinedAt.isAfter(now);
	}

	// One row tracks the membership lifecycle for each user and society.
	@PrePersist
	@PreUpdate
	private void validateDates() {
		if (expiresAt != null && !expiresAt.isAfter(joinedAt)) {
			throw new IllegalArgumentException("expiresAt must be after joinedAt");
		}
	}
}
