package com.unswsoc.backend.repository;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.VoteBallot;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoteBallotRepository extends JpaRepository<VoteBallot, UUID> {

	List<VoteBallot> findAllByVoteId(UUID voteId);

	long countByVoteId(UUID voteId);
}
