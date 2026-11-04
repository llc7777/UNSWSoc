package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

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
import com.unswsoc.backend.exception.AlreadyVotedException;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotEligibleToVoteException;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.exception.VoteNotOpenException;
import com.unswsoc.backend.exception.VotingProofRequiredException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;

@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(BallotService.class)
class BallotServiceTests {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
	private static final Instant LAST_WEEK = Instant.parse("2026-10-05T02:00:00Z");
	private static final Instant THREE_DAYS_AGO = Instant.parse("2026-10-09T02:00:00Z");
	private static final Instant YESTERDAY = Instant.parse("2026-10-11T02:00:00Z");
	private static final Instant TOMORROW = Instant.parse("2026-10-13T02:00:00Z");
	/** 31 Dec 2026, 23:59:59 in Sydney (UTC+11). */
	private static final Instant END_OF_YEAR = Instant.parse("2026-12-31T12:59:59Z");

	@TestConfiguration
	static class FixedClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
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
	private VoteRepository votes;

	@Autowired
	private VoteOptionRepository options;

	@Autowired
	private VoteBallotRepository castBallots;

	@Autowired
	private CredentialVerificationResultRepository verifications;

	@Autowired
	private FakeVotingProofs proofs;

	private Society chess;
	private User member;
	private Vote vote;
	private VoteOption alex;

	@BeforeEach
	void openVote() {
		chess = society("Ballot Chess Club");
		member = user("Ballot Member");
		memberships.save(new Membership(member, chess, MembershipStatus.ACTIVE, JAN, END_OF_YEAR));
		// Open since yesterday, closes tomorrow, members who joined by last week can vote
		vote = vote("ballot-president", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW, LAST_WEEK);
		alex = options.save(new VoteOption(vote, "Alex", 1));
		options.save(new VoteOption(vote, "Sam", 2));
	}

	private Society society(String name) {
		return societies.save(new Society(SocietyService.slugOf(name), name, "About " + name,
				SocietyStatus.APPROVED));
	}

	private User user(String name) {
		return users.save(new User(name, SocietyService.slugOf(name) + "@example.test", UserStatus.ACTIVE));
	}

	private Vote vote(String slug, Society society, VoteStatus status, Instant opensAt, Instant closesAt,
			Instant cutoff) {
		return votes.save(new Vote(slug, society, "President 2027", "Choose the next president",
				opensAt, closesAt, cutoff, status));
	}

	/** The voter showed their membership credential for this vote (the wallet step is tested in VotingProofServiceTest). */
	private CredentialVerificationResult proved(User voter, Vote forVote) {
		CredentialVerificationResult proof = verifications.save(new CredentialVerificationResult(voter, null,
				VerificationPurpose.VOTING_ELIGIBILITY, VerificationStatus.VALID, NOW));
		proofs.allow(voter.getId(), forVote.getId(), proof.getId());
		return proof;
	}

	@Test
	void currentMemberCastsABallot() {
		CredentialVerificationResult proof = proved(member, vote);

		MyBallotResponse response = ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());

		assertThat(response.voted()).isTrue();
		assertThat(response.castAt()).isEqualTo(NOW);
		assertThat(castBallots.findByVoteIdAndUserId(vote.getId(), member.getId()))
				.hasValueSatisfying(ballot -> {
					assertThat(ballot.getOption().getId()).isEqualTo(alex.getId());
					assertThat(ballot.getVerificationResult().getId()).isEqualTo(proof.getId());
				});
	}

	@Test
	void mineSaysWhetherTheMemberHasVoted() {
		assertThat(ballots.mine(member.getId(), chess.getId(), vote.getId()).voted()).isFalse();

		proved(member, vote);
		ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());

		assertThat(ballots.mine(member.getId(), chess.getId(), vote.getId()).voted()).isTrue();
	}

	@Test
	void secondBallotIsRefused() {
		proved(member, vote);
		ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());

		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(AlreadyVotedException.class);
	}

	@Test
	void nonMemberAndLapsedMemberAreRefused() {
		User outsider = user("Ballot Outsider");
		User lapsed = user("Ballot Lapsed");
		memberships.save(new Membership(lapsed, chess, MembershipStatus.ACTIVE, JAN, LAST_WEEK));

		assertThatThrownBy(() -> ballots.cast(outsider.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(NotSocietyMemberException.class);
		assertThatThrownBy(() -> ballots.cast(lapsed.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(NotSocietyMemberException.class);
	}

	@Test
	void memberWhoJoinedAfterTheCutoffIsRefused() {
		User newcomer = user("Ballot Newcomer");
		memberships.save(new Membership(newcomer, chess, MembershipStatus.ACTIVE, THREE_DAYS_AGO, END_OF_YEAR));

		assertThatThrownBy(() -> ballots.cast(newcomer.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(NotEligibleToVoteException.class);
	}

	@Test
	void voteThatIsNotOpenRefusesBallots() {
		Vote upcoming = vote("ballot-upcoming", chess, VoteStatus.OPEN, TOMORROW,
				TOMORROW.plusSeconds(86_400), LAST_WEEK);
		Vote pastClose = vote("ballot-past-close", chess, VoteStatus.OPEN, LAST_WEEK, YESTERDAY, LAST_WEEK);
		Vote closed = vote("ballot-closed", chess, VoteStatus.CLOSED, YESTERDAY, TOMORROW, LAST_WEEK);

		for (Vote notOpen : new Vote[] {upcoming, pastClose, closed}) {
			VoteOption option = options.save(new VoteOption(notOpen, "Alex", 1));
			assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), notOpen.getId(), option.getId()))
					.isInstanceOf(VoteNotOpenException.class);
		}
	}

	@Test
	void optionFromAnotherVoteIsRefused() {
		Vote other = vote("ballot-other", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW, LAST_WEEK);
		VoteOption otherOption = options.save(new VoteOption(other, "Jo", 1));

		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), otherOption.getId()))
				.isInstanceOf(InvalidVoteException.class);
	}

	@Test
	void voteFromAnotherSocietyIsNotFound() {
		Society film = society("Ballot Film Club");

		assertThatThrownBy(() -> ballots.cast(member.getId(), film.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VoteNotFoundException.class);
		assertThatThrownBy(() -> ballots.mine(member.getId(), film.getId(), vote.getId()))
				.isInstanceOf(VoteNotFoundException.class);
	}

	@Test
	void ballotWithoutAWalletProofIsRefused() {
		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VotingProofRequiredException.class);
		assertThat(castBallots.findByVoteIdAndUserId(vote.getId(), member.getId())).isEmpty();
	}

	@Test
	void proofForAnotherVoteCannotBeUsed() {
		Vote other = vote("ballot-treasurer", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW, LAST_WEEK);
		proved(member, other);

		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VotingProofRequiredException.class);
	}

	@Test
	void requireEligibleRefusesBeforeAnyWalletStep() {
		User newcomer = user("Ballot Late Joiner");
		memberships.save(new Membership(newcomer, chess, MembershipStatus.ACTIVE, THREE_DAYS_AGO, END_OF_YEAR));

		assertThat(ballots.requireEligible(member.getId(), chess.getId(), vote.getId()).getId()).isEqualTo(vote.getId());
		assertThatThrownBy(() -> ballots.requireEligible(newcomer.getId(), chess.getId(), vote.getId()))
				.isInstanceOf(NotEligibleToVoteException.class);
	}
}
