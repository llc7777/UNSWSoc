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
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VerificationPurpose;
import com.unswsoc.backend.entity.VerificationStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.BallotRefusal;
import com.unswsoc.backend.exception.BallotRefusedException;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.exception.VotingProofRequiredException;
import com.unswsoc.backend.repository.CredentialVerificationResultRepository;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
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
@Import({BallotService.class, MembershipHistory.class})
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
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository roleAssignments;

	private Society chess;
	private User member;
	private Vote vote;
	private VoteOption alex;

	@BeforeEach
	void openVote() {
		chess = society("Ballot Chess Club");
		member = user("Ballot Member");
		joined(new Membership(member, chess, MembershipStatus.ACTIVE, JAN, END_OF_YEAR));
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

	private static void assertRefused(ThrowingCallable cast, BallotRefusal reason) {
		assertThatThrownBy(cast).isInstanceOfSatisfying(BallotRefusedException.class,
				refused -> assertThat(refused.reason()).isEqualTo(reason));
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
		Membership membership = memberships.findByUserIdAndSocietyId(voter.getId(), forVote.getSociety().getId())
				.orElseThrow();
		proofs.allow(voter.getId(), forVote.getId(), proof.getId(), membership.getEffectiveCredentialReference());
		return proof;
	}

	@Test
	void currentMemberCastsABallot() {
		CredentialVerificationResult proof = proved(member, vote);

		MyBallotResponse response = ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());

		assertThat(response.voted()).isTrue();
		assertThat(response.castAt()).isNull();
		assertStoredPairs(vote, 1);
		var participation = castParticipations.findByVoteIdAndUserId(vote.getId(), member.getId()).orElseThrow();
		var ballot = castBallots.findAllByVoteId(vote.getId()).getFirst();
		assertThat(ballot.getOption().getId()).isEqualTo(alex.getId());
		assertThat(ballot.getId()).isNotNull().isNotEqualTo(participation.getId());
		assertThat(participation.getUser().getId()).isEqualTo(member.getId());
		assertThat(participation.getVerificationResult().getId()).isEqualTo(proof.getId());
	}

	@Test
	void mineSaysWhetherTheMemberHasVoted() {
		assertThat(ballots.mine(member.getId(), chess.getId(), vote.getId()).voted()).isFalse();

		proved(member, vote);
		ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());

		var response = ballots.mine(member.getId(), chess.getId(), vote.getId());
		assertThat(response.voted()).isTrue();
		assertThat(response.castAt()).isNull();
		assertStoredPairs(vote, 1);
	}

	@Test
	void secondBallotIsRefused() {
		proved(member, vote);
		ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());

		assertRefused(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()),
				BallotRefusal.ALREADY_VOTED);
		assertStoredPairs(vote, 1);
	}

	@Test
	void eachMembershipProblemHasItsOwnReason() {
		User outsider = user("Ballot Outsider");
		User lapsed = user("Ballot Lapsed");
		User revoked = user("Ballot Revoked");
		User early = user("Ballot Early");
		joined(new Membership(lapsed, chess, MembershipStatus.ACTIVE, JAN, LAST_WEEK));
		joined(new Membership(revoked, chess, MembershipStatus.REVOKED, JAN, END_OF_YEAR));
		joined(new Membership(early, chess, MembershipStatus.ACTIVE, TOMORROW, END_OF_YEAR));

		assertRefused(() -> ballots.cast(outsider.getId(), chess.getId(), vote.getId(), alex.getId()),
				BallotRefusal.NOT_A_MEMBER);
		assertRefused(() -> ballots.cast(lapsed.getId(), chess.getId(), vote.getId(), alex.getId()),
				BallotRefusal.MEMBERSHIP_EXPIRED);
		assertRefused(() -> ballots.cast(revoked.getId(), chess.getId(), vote.getId(), alex.getId()),
				BallotRefusal.MEMBERSHIP_REVOKED);
		assertRefused(() -> ballots.cast(early.getId(), chess.getId(), vote.getId(), alex.getId()),
				BallotRefusal.MEMBERSHIP_NOT_STARTED);
		assertStoredPairs(vote, 0);
	}

	@Test
	void memberWhoJoinedAfterTheCutoffIsRefused() {
		User newcomer = user("Ballot Newcomer");
		joined(new Membership(newcomer, chess, MembershipStatus.ACTIVE, THREE_DAYS_AGO, END_OF_YEAR));

		assertRefused(() -> ballots.cast(newcomer.getId(), chess.getId(), vote.getId(), alex.getId()),
				BallotRefusal.JOINED_AFTER_CUTOFF);
		assertStoredPairs(vote, 0);
	}

	@Test
	void voteThatIsNotOpenRefusesBallots() {
		Vote upcoming = vote("ballot-upcoming", chess, VoteStatus.OPEN, TOMORROW,
				TOMORROW.plusSeconds(86_400), LAST_WEEK);
		Vote pastClose = vote("ballot-past-close", chess, VoteStatus.OPEN, LAST_WEEK, YESTERDAY, LAST_WEEK);
		Vote closed = vote("ballot-closed", chess, VoteStatus.CLOSED, YESTERDAY, TOMORROW, LAST_WEEK);

		for (Vote notOpen : new Vote[] {upcoming, pastClose, closed}) {
			VoteOption option = options.save(new VoteOption(notOpen, "Alex", 1));
			assertRefused(() -> ballots.cast(member.getId(), chess.getId(), notOpen.getId(), option.getId()),
					BallotRefusal.VOTE_NOT_OPEN);
			assertStoredPairs(notOpen, 0);
		}
	}

	@Test
	void optionFromAnotherVoteIsRefused() {
		Vote other = vote("ballot-other", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW, LAST_WEEK);
		VoteOption otherOption = options.save(new VoteOption(other, "Jo", 1));

		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), otherOption.getId()))
				.isInstanceOf(InvalidVoteException.class);
		assertStoredPairs(vote, 0);
	}

	@Test
	void voteFromAnotherSocietyIsNotFound() {
		Society film = society("Ballot Film Club");

		assertThatThrownBy(() -> ballots.cast(member.getId(), film.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VoteNotFoundException.class);
		assertRefused(() -> ballots.mine(member.getId(), film.getId(), vote.getId()), BallotRefusal.NOT_A_MEMBER);
	}

	@Test
	void mineIsOnlyForMembersAndExecutives() {
		User outsider = user("Ballot Mine Outsider");
		User executive = user("Ballot Mine Executive");
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		roleAssignments.save(new RoleAssignment(executive, role, chess));

		assertRefused(() -> ballots.mine(outsider.getId(), chess.getId(), vote.getId()), BallotRefusal.NOT_A_MEMBER);
		assertThat(ballots.mine(executive.getId(), chess.getId(), vote.getId()).voted()).isFalse();
	}

	@Test
	void ballotWithoutAWalletProofIsRefused() {
		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VotingProofRequiredException.class);
		assertThat(castParticipations.findByVoteIdAndUserId(vote.getId(), member.getId())).isEmpty();
		assertStoredPairs(vote, 0);
	}

	@Test
	void proofForAnotherVoteCannotBeUsed() {
		Vote other = vote("ballot-treasurer", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW, LAST_WEEK);
		proved(member, other);

		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VotingProofRequiredException.class);
		assertStoredPairs(vote, 0);
	}

	private void assertStoredPairs(Vote forVote, long expected) {
		assertThat(castParticipations.countByVoteId(forVote.getId())).isEqualTo(expected);
		assertThat(castBallots.countByVoteId(forVote.getId())).isEqualTo(expected);
	}

	@Test
	void renewalInvalidatesAnAlreadyVerifiedProofAndPreservesContinuousVotingEligibility() {
		Membership membership = memberships.findByUserIdAndSocietyId(member.getId(), chess.getId()).orElseThrow();
		CredentialVerificationResult previousProof = proved(member, vote);
		membership.activateRenewal(END_OF_YEAR.plusSeconds(86_400), java.util.UUID.randomUUID(),
				"renewed-issuance", NOW);
		memberships.saveAndFlush(membership);
		history.renewed(membership, NOW, NOW);

		assertThatThrownBy(() -> ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId()))
				.isInstanceOf(VotingProofRequiredException.class);
		assertStoredPairs(vote, 0);
		assertThat(castParticipations.findByVoteIdAndUserId(vote.getId(), member.getId())).isEmpty();
		assertThat(membership.getJoinedAt()).isEqualTo(JAN);
		CredentialVerificationResult replacementProof = proved(member, vote);
		MyBallotResponse response = ballots.cast(member.getId(), chess.getId(), vote.getId(), alex.getId());
		assertThat(response.voted()).isTrue();
		assertThat(response.castAt()).isNull();
		assertStoredPairs(vote, 1);
		var participation = castParticipations.findByVoteIdAndUserId(vote.getId(), member.getId()).orElseThrow();
		assertThat(participation.getVerificationResult().getId()).isEqualTo(replacementProof.getId())
				.isNotEqualTo(previousProof.getId());
		var ballot = castBallots.findAllByVoteId(vote.getId()).getFirst();
		assertThat(ballot.getId()).isNotEqualTo(participation.getId());
		assertThat(ballot.getOption().getId()).isEqualTo(alex.getId());
	}

	@Test
	void renewingAfterALapseStartsANewRunEvenThoughJoinedAtIsKept() {
		User returning = user("Ballot Lapsed Renewer");
		Membership lapsed = joined(new Membership(returning, chess, MembershipStatus.ACTIVE, JAN, THREE_DAYS_AGO));
		lapsed.activateRenewal(END_OF_YEAR, java.util.UUID.randomUUID(), "lapsed-renewal", YESTERDAY);
		memberships.saveAndFlush(lapsed);
		history.renewed(lapsed, YESTERDAY, YESTERDAY);

		assertThat(lapsed.getJoinedAt()).isEqualTo(JAN);
		assertRefused(() -> ballots.requireEligible(returning.getId(), chess.getId(), vote.getId()),
				BallotRefusal.JOINED_AFTER_CUTOFF);
	}

	@Test
	void requireEligibleRefusesBeforeAnyWalletStep() {
		User newcomer = user("Ballot Late Joiner");
		joined(new Membership(newcomer, chess, MembershipStatus.ACTIVE, THREE_DAYS_AGO, END_OF_YEAR));

		assertThat(ballots.requireEligible(member.getId(), chess.getId(), vote.getId()).getId()).isEqualTo(vote.getId());
		assertRefused(() -> ballots.requireEligible(newcomer.getId(), chess.getId(), vote.getId()),
				BallotRefusal.JOINED_AFTER_CUTOFF);
	}

	// Saves the membership with its history, as approving an application would
	private Membership joined(Membership membership) {
		Membership saved = memberships.save(membership);
		history.joined(saved);
		return saved;
	}
}
