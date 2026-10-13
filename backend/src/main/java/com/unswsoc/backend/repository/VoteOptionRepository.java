package com.unswsoc.backend.repository;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.VoteOption;
import org.springframework.data.jpa.repository.JpaRepository;

public interface VoteOptionRepository extends JpaRepository<VoteOption, UUID> {

	Optional<VoteOption> findByVoteIdAndPosition(UUID voteId, int position);

	List<VoteOption> findAllByVoteIdOrderByPositionAsc(UUID voteId);
}
