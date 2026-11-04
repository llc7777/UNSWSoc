package com.unswsoc.backend.entity;

import java.util.Objects;
import java.util.UUID;

import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinColumns;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.PrePersist;
import jakarta.persistence.PreUpdate;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

@Entity
@Table(name = "vote_ballots",
		indexes = @Index(name = "idx_vote_ballot_vote_option", columnList = "vote_id, option_id"))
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

	// Participation holds voter and proof; choices contain no participation reference.
	public VoteBallot(VoteOption option) {
		this.option = Objects.requireNonNull(option, "option is required");
		this.vote = Objects.requireNonNull(option.getVote(), "option vote is required");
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
	}
}
