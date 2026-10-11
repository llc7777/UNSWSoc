package com.unswsoc.backend.membership;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import java.time.Instant;

/**
 * A user's membership of a society. It is active until expiresAt.
 * Societies and users are referenced by ID until the shared data model (H18CBANANA-2) lands.
 */
@Entity
@Table(name = "memberships", uniqueConstraints = @UniqueConstraint(columnNames = {"society_id", "user_id"}))
public class Membership {

	@Id
	@GeneratedValue(strategy = GenerationType.IDENTITY)
	private Long id;

	@Column(name = "society_id", nullable = false)
	private Long societyId;

	@Column(name = "user_id", nullable = false)
	private Long userId;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 16)
	private MembershipRole role;

	@Column(name = "started_at", nullable = false)
	private Instant startedAt;

	@Column(name = "expires_at", nullable = false)
	private Instant expiresAt;

	protected Membership() {}

	public Membership(Long societyId, Long userId, MembershipRole role, Instant startedAt, Instant expiresAt) {
		this.societyId = societyId;
		this.userId = userId;
		this.role = role;
		this.startedAt = startedAt;
		this.expiresAt = expiresAt;
	}

	/**
	 * Starts a new term as an ordinary member. An executive whose membership lapsed comes back as a
	 * member, because an application never grants an executive role.
	 */
	void rejoin(Instant startedAt, Instant expiresAt) {
		this.role = MembershipRole.MEMBER;
		this.startedAt = startedAt;
		this.expiresAt = expiresAt;
	}

	public Long getId() {
		return id;
	}

	public Long getSocietyId() {
		return societyId;
	}

	public Long getUserId() {
		return userId;
	}

	public MembershipRole getRole() {
		return role;
	}

	public Instant getStartedAt() {
		return startedAt;
	}

	public Instant getExpiresAt() {
		return expiresAt;
	}
}
