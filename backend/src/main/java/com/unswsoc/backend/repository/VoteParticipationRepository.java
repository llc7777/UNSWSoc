package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.VoteParticipation;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoteParticipationRepository extends JpaRepository<VoteParticipation, UUID> {

	Optional<VoteParticipation> findByVoteIdAndUserId(UUID voteId, UUID userId);

	List<VoteParticipation> findAllByVoteId(UUID voteId);

	List<VoteParticipation> findAllByUserId(UUID userId);

	long countByVoteId(UUID voteId);
}
