package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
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

@Entity
@Table(name = "attendance_records", uniqueConstraints = @UniqueConstraint(
		name = "uk_attendance_event_user", columnNames = {"event_id", "user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AttendanceRecord {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "event_id", nullable = false)
	private Event event;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "verification_result_id")
	private CredentialVerificationResult verificationResult;

	@Column(name = "checked_in_at", nullable = false)
	private Instant checkedInAt;

	public AttendanceRecord(Event event, User user, CredentialVerificationResult verificationResult,
			Instant checkedInAt) {
		this.event = Objects.requireNonNull(event, "event is required");
		this.user = Objects.requireNonNull(user, "user is required");
		this.verificationResult = verificationResult;
		this.checkedInAt = Objects.requireNonNull(checkedInAt, "checkedInAt is required");
		validateVerification();
	}

	// Link outcome metadata only; an optional result must validate this user's event eligibility.
	@PrePersist
	@PreUpdate
	private void validateVerification() {
		if (verificationResult != null) {
			User verifiedUser = verificationResult.getUser();
			boolean sameUser = user == verifiedUser
					|| (user.getId() != null && user.getId().equals(verifiedUser.getId()));
			if (!sameUser || verificationResult.getVerificationPurpose() != VerificationPurpose.EVENT_CHECK_IN
					|| verificationResult.getVerificationStatus() != VerificationStatus.VALID) {
				throw new IllegalArgumentException("Attendance requires a valid event verification for the same user");
			}
		}
	}
}
