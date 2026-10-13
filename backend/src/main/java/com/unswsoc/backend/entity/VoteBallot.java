package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "vote_ballots", uniqueConstraints = @UniqueConstraint(
		name = "uk_vote_ballot_vote_user", columnNames = {"vote_id", "user_id"}))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VoteBallot {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "vote_id", nullable = false, insertable = false, updatable = false)
	private Vote vote;

	// The composite foreign key prevents a ballot from selecting another vote's option.
	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumns(value = {
			@JoinColumn(name = "option_id", referencedColumnName = "id", nullable = false),
			@JoinColumn(name = "vote_id", referencedColumnName = "vote_id", nullable = false)
	}, foreignKey = @ForeignKey(name = "fk_vote_ballot_option"))
	private VoteOption option;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "user_id", nullable = false)
	private User user;

	@ManyToOne(fetch = FetchType.LAZY)
	@JoinColumn(name = "verification_result_id")
	private CredentialVerificationResult verificationResult;

	@Column(name = "cast_at", nullable = false)
	private Instant castAt;

	public VoteBallot(VoteOption option, User user, CredentialVerificationResult verificationResult, Instant castAt) {
		this.option = Objects.requireNonNull(option, "option is required");
		this.vote = Objects.requireNonNull(option.getVote(), "option vote is required");
		this.user = Objects.requireNonNull(user, "user is required");
		this.verificationResult = verificationResult;
		this.castAt = Objects.requireNonNull(castAt, "castAt is required");
		validateRelationships();
	}

	@PrePersist
	@PreUpdate
	private void validateRelationships() {
		Vote optionVote = option.getVote();
		boolean sameVote = vote == optionVote
				|| (vote.getId() != null && vote.getId().equals(optionVote.getId()));
		if (!sameVote) {
			throw new IllegalArgumentException("The ballot option must belong to the ballot vote");
		}
		if (verificationResult != null) {
			User verifiedUser = verificationResult.getUser();
			boolean sameUser = user == verifiedUser
					|| (user.getId() != null && user.getId().equals(verifiedUser.getId()));
			if (!sameUser || verificationResult.getVerificationPurpose() != VerificationPurpose.VOTING_ELIGIBILITY
					|| verificationResult.getVerificationStatus() != VerificationStatus.VALID) {
				throw new IllegalArgumentException("A ballot requires a valid voting verification for the same user");
			}
		}
	}
}
