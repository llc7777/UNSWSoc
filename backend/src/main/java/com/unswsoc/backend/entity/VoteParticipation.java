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

/** Records that a member voted without storing their ballot choice (H18CBANANA-27). */
@Entity
@Table(name = "vote_participations", uniqueConstraints = @UniqueConstraint(
		name = "uk_vote_participation_vote_user", columnNames = {"vote_id", "user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VoteParticipation {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "vote_id", nullable = false)
	private Vote vote;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "verification_result_id")
	private CredentialVerificationResult verificationResult;

	@Column(name = "cast_at", nullable = false)
	private Instant castAt;

	public VoteParticipation(Vote vote, User user, CredentialVerificationResult verificationResult, Instant castAt) {
		this.vote = Objects.requireNonNull(vote, "vote is required");
		this.user = Objects.requireNonNull(user, "user is required");
		this.verificationResult = verificationResult;
		this.castAt = Objects.requireNonNull(castAt, "castAt is required");
		validateVerification();
	}

	@PrePersist
	@PreUpdate
	private void validateVerification() {
		if (verificationResult == null) {
			return;
		}
		User verifiedUser = verificationResult.getUser();
		boolean sameUser = user == verifiedUser
				|| (user.getId() != null && user.getId().equals(verifiedUser.getId()));
		if (!sameUser || verificationResult.getVerificationPurpose() != VerificationPurpose.VOTING_ELIGIBILITY
				|| verificationResult.getVerificationStatus() != VerificationStatus.VALID) {
			throw new IllegalArgumentException("Participation requires a valid voting verification for the same user");
		}
	}
}
