package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import com.unswsoc.backend.dto.MyBallotResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** One member double-clicking Vote: two real overlapping transactions, only one ballot. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(BallotService.class)
class BallotConcurrencyTests {

	@TestConfiguration
	static class SystemClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.systemUTC();
		}
	}

	@Autowired
	private BallotService ballots;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private VoteRepository votes;

	@Autowired
	private VoteOptionRepository options;

	@MockitoSpyBean
	private VoteBallotRepository castBallots;

	@Autowired
	private VoteParticipationRepository participations;

	private Society society;
	private User member;
	private Membership membership;
	private Vote vote;
	private VoteOption option;

	@BeforeEach
	void openVote() {
		Instant now = Instant.now();
		society = societies.save(new Society("race-ballot", "Race Ballot", "About", SocietyStatus.APPROVED));
		member = users.save(new User("Race Voter", "race.voter@race.test", UserStatus.ACTIVE));
		membership = memberships.save(new Membership(member, society, MembershipStatus.ACTIVE,
				now.minus(30, ChronoUnit.DAYS), now.plus(30, ChronoUnit.DAYS)));
		vote = votes.save(new Vote("race-ballot-president", society, "President", "",
				now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS),
				VoteStatus.OPEN));
		option = options.save(new VoteOption(vote, "Alex", 1));
	}

	@AfterEach
	void cleanUp() {
		castBallots.deleteAll(castBallots.findAllByVoteId(vote.getId()));
		participations.deleteAll(participations.findAllByVoteId(vote.getId()));
		options.deleteAll(options.findAllByVoteIdOrderByPositionAsc(vote.getId()));
		votes.delete(vote);
		memberships.delete(membership);
		users.delete(member);
		societies.delete(society);
	}

	@Test
	void doubleClickSavesOneBallotAndRefusesTheOther() throws Exception {
		CyclicBarrier together = new CyclicBarrier(2);

		List<Object> outcomes = List.of(castTogether(together), castTogether(together)).stream()
				.map(CompletableFuture::join)
				.toList();

		assertThat(outcomes).filteredOn(MyBallotResponse.class::isInstance).hasSize(1);
		assertThat(outcomes).filteredOn(BallotRefusedException.class::isInstance).hasSize(1);
		assertThat(castBallots.countByVoteId(vote.getId())).isEqualTo(1);
		assertThat(participations.countByVoteId(vote.getId())).isEqualTo(1);
		var participation = participations.findByVoteIdAndUserId(vote.getId(), member.getId()).orElseThrow();
		assertThat(castBallots.findAllByVoteId(vote.getId())).singleElement()
				.satisfies(ballot -> assertThat(ballot.getId()).isNotEqualTo(participation.getId()));
	}

	@Test
	void failureSavingTheAnonymousChoiceRollsBackParticipation() {
		DataIntegrityViolationException failure = new DataIntegrityViolationException("Choice storage failed");
		doThrow(failure).when(castBallots).saveAndFlush(any(VoteBallot.class));

		assertThatThrownBy(() -> ballots.cast(member.getId(), society.getId(), vote.getId(), option.getId()))
				.isSameAs(failure);
		assertThat(participations.countByVoteId(vote.getId())).isZero();
		assertThat(castBallots.countByVoteId(vote.getId())).isZero();
	}

	private CompletableFuture<Object> castTogether(CyclicBarrier together) {
		return CompletableFuture.supplyAsync(() -> {
			await(together);
			try {
				return ballots.cast(member.getId(), society.getId(), vote.getId(), option.getId());
			} catch (BallotRefusedException refused) {
				return refused;
			}
		});
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
