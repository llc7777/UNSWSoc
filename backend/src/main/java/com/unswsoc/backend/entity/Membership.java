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

	public static final int MAX_REASON_LENGTH = 500;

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

	@Column(name = "credential_reference")
	private UUID credentialReference;

	@Column(name = "current_issuance_id", length = 200)
	private String currentIssuanceId;

	@Column(name = "credential_activated_at")
	private Instant credentialActivatedAt;

	@Column(name = "credential_generation", nullable = false)
	private long credentialGeneration;

	/** Set when an executive revokes the membership, with who and why. Cleared if it is approved again. */
	@Column(name = "revoked_at")
	private Instant revokedAt;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "revoked_by_id")
	private User revokedBy;

	@Column(name = "revocation_reason", length = MAX_REASON_LENGTH)
	private String revocationReason;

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
		this.revokedAt = null;
		this.revokedBy = null;
		this.revocationReason = null;
		this.joinedAt = Objects.requireNonNull(joinedAt, "joinedAt is required");
		this.expiresAt = expiresAt;
		// Rejoining must never revive a credential from an earlier membership term.
		this.credentialReference = UUID.randomUUID();
		this.currentIssuanceId = null;
		this.credentialActivatedAt = joinedAt;
		this.credentialGeneration++;
		validateDates();
	}

	public UUID getEffectiveCredentialReference() {
		return credentialReference == null ? id : credentialReference;
	}

	/** Called only by trusted initial issuance integration after its issued claims have been matched. */
	public void linkInitialIssuance(String issuanceId, Instant activatedAt) {
		if (currentIssuanceId != null || issuanceId == null || issuanceId.isBlank()) {
			throw new IllegalStateException("An unlinked membership and trusted issuance reference are required");
		}
		this.currentIssuanceId = issuanceId;
		this.credentialActivatedAt = Objects.requireNonNull(activatedAt, "activatedAt is required");
	}

	/** Activates a confirmed replacement authorized before expiry, preserving continuous membership. */
	public void activateRenewal(Instant newExpiry, UUID newCredentialReference, String issuanceId, Instant activationTime) {
		Objects.requireNonNull(newExpiry, "newExpiry is required");
		Objects.requireNonNull(newCredentialReference, "credential reference is required");
		Objects.requireNonNull(activationTime, "activationTime is required");
		if (status == MembershipStatus.REVOKED || expiresAt == null || !newExpiry.isAfter(expiresAt)
				|| !newExpiry.isAfter(activationTime) || newCredentialReference.equals(getEffectiveCredentialReference())
				|| issuanceId == null || issuanceId.isBlank() || issuanceId.equals(currentIssuanceId)) {
			throw new IllegalStateException("A current replacement credential and a longer term are required");
		}
		status = MembershipStatus.ACTIVE;
		expiresAt = newExpiry;
		credentialReference = newCredentialReference;
		currentIssuanceId = issuanceId;
		credentialActivatedAt = activationTime;
		credentialGeneration++;
		validateDates();
	}


	/**
	 * Ends the membership, whether or not its term has run out, and records who did it and why. The reason is
	 * kept for the executives; it is trimmed and must say something.
	 */
	public void revoke(User by, String reason, Instant now) {
		Objects.requireNonNull(by, "revokedBy is required");
		Objects.requireNonNull(now, "revokedAt is required");
		String trimmed = reason == null ? "" : reason.strip();
		if (trimmed.isEmpty() || trimmed.length() > MAX_REASON_LENGTH) {
			throw new IllegalArgumentException("A revocation needs a reason of 1 to " + MAX_REASON_LENGTH + " characters");
		}
		if (status == MembershipStatus.REVOKED) {
			throw new IllegalStateException("Membership is already revoked");
		}
		this.status = MembershipStatus.REVOKED;
		this.revokedAt = now;
		this.revokedBy = by;
		this.revocationReason = trimmed;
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
