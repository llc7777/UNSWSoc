package com.unswsoc.backend.repository;

import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.entity.VoteBallot;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/** Ballot counts per option, without loading ballots or who cast them (H18CBANANA-28). */
public interface VoteTallyRepository extends Repository<VoteBallot, UUID> {

	@Query("""
			SELECT ballot.option.id AS optionId, COUNT(ballot) AS votes
			FROM VoteBallot ballot
			WHERE ballot.vote.id = :voteId
			GROUP BY ballot.option.id
			""")
	List<OptionCount> countByOption(@Param("voteId") UUID voteId);

	interface OptionCount {
		UUID getOptionId();

		long getVotes();
	}
}
