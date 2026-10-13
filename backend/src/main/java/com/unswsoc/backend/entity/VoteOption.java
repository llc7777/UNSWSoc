package com.unswsoc.backend.entity;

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
import org.hibernate.annotations.Check;

@Entity
@Table(name = "vote_options", uniqueConstraints = {
		@UniqueConstraint(name = "uk_vote_option_position", columnNames = {"vote_id", "position"}),
		@UniqueConstraint(name = "uk_vote_option_id_vote", columnNames = {"id", "vote_id"})
})
@Check(constraints = "position >= 1")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class VoteOption {

	@Id
	@GeneratedValue(strategy = GenerationType.UUID)
	private UUID id;

	// Register the composite foreign key's target column before Hibernate binds associations.
	@Column(name = "vote_id", nullable = false, insertable = false, updatable = false)
	@Getter(AccessLevel.NONE)
	private UUID voteId;

	@ManyToOne(fetch = FetchType.LAZY, optional = false)
	@JoinColumn(name = "vote_id", nullable = false)
	private Vote vote;

	@Column(nullable = false, length = 150)
	private String label;

	@Column(nullable = false)
	private int position;

	public VoteOption(Vote vote, String label, int position) {
		this.vote = Objects.requireNonNull(vote, "vote is required");
		this.label = Objects.requireNonNull(label, "label is required");
		this.position = position;
		if (label.isBlank()) {
			throw new IllegalArgumentException("label must not be blank");
		}
		validatePosition();
	}

	@PrePersist
	@PreUpdate
	private void validatePosition() {
		voteId = vote.getId();
		if (position < 1) {
			throw new IllegalArgumentException("position must be at least 1");
		}
	}
}
