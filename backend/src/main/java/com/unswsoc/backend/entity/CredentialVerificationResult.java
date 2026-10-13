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
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "credential_verification_results")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class CredentialVerificationResult {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "application_id")
	private MembershipApplication application;

	@Enumerated(EnumType.STRING)
	@Column(name = "verification_purpose", nullable = false, length = 30)
	private VerificationPurpose verificationPurpose;

	@Enumerated(EnumType.STRING)
	@Column(name = "verification_status", nullable = false, length = 20)
	private VerificationStatus verificationStatus;

	@Column(name = "verified_at", nullable = false)
	private Instant verifiedAt;

	// Store outcome metadata only; credentials, tokens and provider payloads never belong here.
	public CredentialVerificationResult(User user, MembershipApplication application,
			VerificationPurpose verificationPurpose, VerificationStatus verificationStatus, Instant verifiedAt) {
		this.user = Objects.requireNonNull(user, "user is required");
		this.application = application;
		this.verificationPurpose = Objects.requireNonNull(verificationPurpose, "verificationPurpose is required");
		this.verificationStatus = Objects.requireNonNull(verificationStatus, "verificationStatus is required");
		this.verifiedAt = Objects.requireNonNull(verifiedAt, "verifiedAt is required");
		validateApplicant();
	}

	@PrePersist
	@PreUpdate
	private void validateApplicant() {
		if (application != null) {
			User applicant = application.getApplicant();
			boolean sameUser = applicant == user
					|| (user.getId() != null && user.getId().equals(applicant.getId()));
			if (!sameUser) {
				throw new IllegalArgumentException("The verification user must match the application applicant");
			}
		}
	}
}
