package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.VoteBallot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoteBallotRepository extends JpaRepository<VoteBallot, UUID> {

	Optional<VoteBallot> findByVoteIdAndUserId(UUID voteId, UUID userId);

	List<VoteBallot> findAllByVoteId(UUID voteId);

	List<VoteBallot> findAllByUserId(UUID userId);

	long countByVoteId(UUID voteId);
}
