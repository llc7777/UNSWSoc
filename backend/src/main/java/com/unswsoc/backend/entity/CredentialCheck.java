package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.Immutable;

/**
 * One entry in the credential check log. It records that a check happened and how it ended, never what the
 * credential said: no claims, no student ID, no tokens. Immutable here and append-only in the database.
 */
@Entity
@Immutable
@Table(name = "credential_check_log")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CredentialCheck {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@Column(name = "checked_at", nullable = false, updatable = false)
	private Instant checkedAt;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 30, updatable = false)
	private CredentialCheckAction action;

	@Enumerated(EnumType.STRING)
	@Column(nullable = false, length = 10, updatable = false)
	private CredentialCheckResult result;

	/** A code such as CREDENTIAL_EXPIRED, or VERIFIED when the check passed. */
	@Column(nullable = false, length = 60, updatable = false)
	private String reason;

	/** The account the check was for, when the credential got far enough to identify one. */
	@Column(name = "user_id", updatable = false)
	private UUID userId;

	@Column(name = "society_id", updatable = false)
	private UUID societyId;

	@Column(name = "event_id", updatable = false)
	private UUID eventId;

	@Column(name = "request_id", length = 64, updatable = false)
	private String requestId;

	public CredentialCheck(Instant checkedAt, CredentialCheckAction action, CredentialCheckResult result,
			String reason, UUID userId, UUID societyId, UUID eventId, String requestId) {
		this.checkedAt = Objects.requireNonNull(checkedAt, "checkedAt is required");
		this.action = Objects.requireNonNull(action, "action is required");
		this.result = Objects.requireNonNull(result, "result is required");
		this.reason = Objects.requireNonNull(reason, "reason is required");
		this.userId = userId;
		this.societyId = societyId;
		this.eventId = eventId;
		this.requestId = requestId;
	}
}
