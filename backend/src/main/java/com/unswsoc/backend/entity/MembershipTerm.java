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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

// One period of membership, only ever added to; ending an open term early, once, is the only change
@Entity
@Table(name = "membership_terms")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MembershipTerm {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "membership_id", nullable = false, updatable = false)
	private Membership membership;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false, updatable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "society_id", nullable = false, updatable = false)
	private Society society;

	// Start of the continuous run this term belongs to: the date the cut-off is checked against
	@Column(name = "member_since", nullable = false, updatable = false)
	private Instant memberSince;

	@Column(name = "started_at", nullable = false, updatable = false)
	private Instant startedAt;

	@Column(name = "expires_at", updatable = false)
	private Instant expiresAt;

	@Column(name = "ended_at")
	private Instant endedAt;

	@Enumerated(EnumType.STRING)
	@Column(name = "end_reason", length = 20)
	private MembershipTermEnd endReason;

	@Column(name = "recorded_at", nullable = false, updatable = false)
	private Instant recordedAt;

	public MembershipTerm(Membership membership, Instant memberSince, Instant startedAt, Instant expiresAt,
			Instant recordedAt) {
		this.membership = Objects.requireNonNull(membership, "membership is required");
		this.user = membership.getUser();
		this.society = membership.getSociety();
		this.memberSince = Objects.requireNonNull(memberSince, "memberSince is required");
		this.startedAt = Objects.requireNonNull(startedAt, "startedAt is required");
		this.expiresAt = expiresAt;
		this.recordedAt = Objects.requireNonNull(recordedAt, "recordedAt is required");
		if (memberSince.isAfter(startedAt) || expiresAt != null && !expiresAt.isAfter(startedAt)) {
			throw new IllegalArgumentException("A term starts no earlier than its run and expires after it starts");
		}
	}

	// Ends the term early. Never moves it before its start, so a past period is never shortened retroactively.
	public void end(MembershipTermEnd reason, Instant at) {
		Objects.requireNonNull(reason, "reason is required");
		Objects.requireNonNull(at, "at is required");
		if (endedAt != null) {
			throw new IllegalStateException("Membership term has already ended");
		}
		this.endedAt = at.isBefore(startedAt) ? startedAt : at;
		this.endReason = reason;
	}

	// Whether this term made them a member at that instant: started, not yet expired and not ended early.
	public boolean covers(Instant at) {
		return !at.isBefore(startedAt)
				&& (expiresAt == null || at.isBefore(expiresAt))
				&& (endedAt == null || at.isBefore(endedAt));
	}
}
