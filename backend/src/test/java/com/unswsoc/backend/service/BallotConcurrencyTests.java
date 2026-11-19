package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import com.unswsoc.backend.dto.MyBallotResponse;
import com.unswsoc.backend.entity.CredentialVerificationResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.exception.BallotRefusal;
import com.unswsoc.backend.exception.VotingProofRequiredException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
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
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** One member double-clicking Vote: two real overlapping transactions, only one ballot. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({BallotService.class, MembershipHistory.class})
class BallotConcurrencyTests {

	@TestConfiguration
	static class SystemClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.systemUTC();
		}

		@Bean
		FakeVotingProofs votingProofs() {
			return new FakeVotingProofs();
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
	private MembershipHistory history;

	@Autowired
	private VoteRepository votes;

	@Autowired
	private VoteOptionRepository options;

	@Autowired
	private VoteBallotRepository castBallots;

	@Autowired
	private VoteParticipationRepository castParticipations;

	@Autowired
	private CredentialVerificationResultRepository verifications;

	@Autowired
	private FakeVotingProofs proofs;

	@Autowired
	private PlatformTransactionManager transactions;

	private Society society;
	private User member;
	private Membership membership;
	private Vote vote;
	private VoteOption option;
	private CredentialVerificationResult proof;

	@BeforeEach
	void openVote() {
		Instant now = Instant.now();
		society = societies.save(new Society("race-ballot", "Race Ballot", "About", SocietyStatus.APPROVED));
		member = users.save(new User("Race Voter", "race.voter@race.test", UserStatus.ACTIVE));
		membership = joined(new Membership(member, society, MembershipStatus.ACTIVE,
				now.minus(30, ChronoUnit.DAYS), now.plus(30, ChronoUnit.DAYS)));
		vote = votes.save(new Vote("race-ballot-president", society, "President", "",
				now.minus(1, ChronoUnit.HOURS), now.plus(1, ChronoUnit.DAYS), now.minus(1, ChronoUnit.HOURS),
				VoteStatus.OPEN));
		option = options.save(new VoteOption(vote, "Alex", 1));
		// One wallet proof: the first click uses it, the second finds the ballot already cast
		proof = verifications.save(new CredentialVerificationResult(member, null,
				VerificationPurpose.VOTING_ELIGIBILITY, VerificationStatus.VALID, now));
		proofs.allow(member.getId(), vote.getId(), proof.getId(), membership.getEffectiveCredentialReference());
	}

	@AfterEach
	void cleanUp() {
		castBallots.deleteAll(castBallots.findAllByVoteId(vote.getId()));
		castParticipations.deleteAll(castParticipations.findAllByVoteId(vote.getId()));
		verifications.delete(proof);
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
		assertThat(castParticipations.countByVoteId(vote.getId())).isEqualTo(1);
		var ballot = castBallots.findAllByVoteId(vote.getId()).getFirst();
		var participation = castParticipations.findByVoteIdAndUserId(vote.getId(), member.getId()).orElseThrow();
		assertThat(ballot.getId()).isNotNull().isNotEqualTo(participation.getId());
		assertThat(ballot.getOption().getId()).isEqualTo(option.getId());
		assertThat(participation.getUser().getId()).isEqualTo(member.getId());
		assertThat(participation.getVerificationResult().getId()).isEqualTo(proof.getId());
		assertThat(outcomes).filteredOn(MyBallotResponse.class::isInstance).singleElement().satisfies(outcome -> {
			MyBallotResponse response = (MyBallotResponse) outcome;
			assertThat(response.castAt()).isNull();
		});
		assertThat(outcomes).filteredOn(BallotRefusedException.class::isInstance).singleElement().satisfies(outcome -> {
			assertThat(((BallotRefusedException) outcome).reason()).isEqualTo(BallotRefusal.ALREADY_VOTED);
		});
	}

	@Test
	void ballotWaitingForRenewalCannotUseThePreviousCredentialsProof() throws Exception {
		CountDownLatch started = new CountDownLatch(1);
		CountDownLatch finished = new CountDownLatch(1);
		AtomicReference<CompletableFuture<RuntimeException>> result = new AtomicReference<>();
		new TransactionTemplate(transactions).executeWithoutResult(status -> {
			Membership locked = memberships.findLockedByUserIdAndSocietyId(member.getId(), society.getId()).orElseThrow();
			result.set(CompletableFuture.supplyAsync(() -> {
				started.countDown();
				try {
					ballots.cast(member.getId(), society.getId(), vote.getId(), option.getId());
					return null;
				} catch (RuntimeException refused) {
					return refused;
				} finally {
					finished.countDown();
				}
			}));
			try {
				assertThat(started.await(10, TimeUnit.SECONDS)).isTrue();
				assertThat(finished.await(100, TimeUnit.MILLISECONDS)).isFalse();
			} catch (InterruptedException interrupted) {
				Thread.currentThread().interrupt();
				throw new IllegalStateException(interrupted);
			}
			locked.activateRenewal(locked.getExpiresAt().plus(365, ChronoUnit.DAYS), UUID.randomUUID(),
					"race-renewed-" + UUID.randomUUID(), Instant.now());
		});

		assertThat(result.get().get(10, TimeUnit.SECONDS)).isInstanceOf(VotingProofRequiredException.class);
		assertThat(castBallots.countByVoteId(vote.getId())).isZero();
		assertThat(castParticipations.countByVoteId(vote.getId())).isZero();
		assertThat(memberships.findById(membership.getId()).orElseThrow().getCredentialGeneration()).isEqualTo(1);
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

	// Saves the membership with its history, as approving an application would
	private Membership joined(Membership membership) {
		Membership saved = memberships.save(membership);
		history.joined(saved);
		return saved;
	}
}
