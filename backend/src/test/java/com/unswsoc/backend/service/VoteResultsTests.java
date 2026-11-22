package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static org.assertj.core.api.Assertions.within;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import com.unswsoc.backend.dto.VoteResultsResponse;
import com.unswsoc.backend.dto.VoteResultsResponse.OptionResult;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteParticipation;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.exception.VoteResultsNotReadyException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.MembershipTermRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import com.unswsoc.backend.repository.VoteTallyRepository;
import jakarta.persistence.EntityManager;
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
@Import({VoteResultsService.class, MembershipHistory.class})
class VoteResultsTests {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
	private static final Instant LAST_WEEK = Instant.parse("2026-10-05T02:00:00Z");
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
	}

	@Autowired
	private VoteResultsService results;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private MembershipHistory history;

	@Autowired
	private MembershipTermRepository terms;

	@Autowired
	private RoleRepository roleTypes;

	@Autowired
	private RoleAssignmentRepository roles;

	@Autowired
	private VoteRepository votes;

	@Autowired
	private EntityManager entityManager;

	@Autowired
	private VoteTallyRepository tallies;

	@Autowired
	private VoteOptionRepository options;

	@Autowired
	private VoteBallotRepository ballots;

	@Autowired
	private VoteParticipationRepository participations;

	private Society chess;
	private User executive;
	private User member;
	private User outsider;

	@BeforeEach
	void createSociety() {
		chess = society("Results Chess Club");
		executive = user("Results Executive");
		member = user("Results Member");
		outsider = user("Results Outsider");
		joined(new Membership(executive, chess, MembershipStatus.ACTIVE, JAN, END_OF_YEAR));
		joined(new Membership(member, chess, MembershipStatus.ACTIVE, JAN, END_OF_YEAR));
		Role role = roleTypes.findById(RoleName.EXECUTIVE)
				.orElseGet(() -> roleTypes.save(new Role(RoleName.EXECUTIVE)));
		roles.save(new RoleAssignment(executive, role, chess, "President"));
	}

	private Society society(String name) {
		return societies.save(new Society(SocietyService.slugOf(name), name, "About " + name,
				SocietyStatus.APPROVED));
	}

	private User user(String name) {
		return users.save(new User(name, SocietyService.slugOf(name) + "@example.test", UserStatus.ACTIVE));
	}

	private Vote vote(String slug, Society society, VoteStatus status, Instant opensAt, Instant closesAt) {
		return votes.save(new Vote(slug, society, "President 2027", "Choose the next president",
				opensAt, closesAt, opensAt, status));
	}

	private VoteOption option(Vote vote, String label, int position) {
		return options.save(new VoteOption(vote, label, position));
	}

	private void ballot(VoteOption option, String voterName) {
		ballotBy(option, user(voterName));
	}

	private void ballotBy(VoteOption option, User voter) {
		participations.save(new VoteParticipation(option.getVote(), voter, null));
		ballots.save(new VoteBallot(option));
	}

	@Test
	void closedVoteShowsCountsPerOptionInOrder() {
		Vote vote = vote("results-closed", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		VoteOption alex = option(vote, "Alex", 1);
		VoteOption sam = option(vote, "Sam", 2);
		option(vote, "Jo", 3);
		ballot(alex, "Results Voter One");
		ballot(alex, "Results Voter Two");
		ballot(sam, "Results Voter Three");

		VoteResultsResponse response = results.results(member.getId(), chess.getId(), vote.getId());

		assertThat(response.closed()).isTrue();
		assertThat(response.totalBallots()).isEqualTo(3);
		assertThat(response.options()).extracting(OptionResult::label, OptionResult::votes)
				.containsExactly(tuple("Alex", 2L), tuple("Sam", 1L), tuple("Jo", 0L));
	}

	@Test
	void voteWhoseCloseTimeHasPassedCountsAsClosed() {
		Vote vote = vote("results-past-close", chess, VoteStatus.OPEN, LAST_WEEK, YESTERDAY);
		option(vote, "Alex", 1);

		assertThat(results.results(member.getId(), chess.getId(), vote.getId()).closed()).isTrue();
	}

	@Test
	void executiveAlsoWaitsUntilTheVoteCloses() {
		Vote vote = vote("results-live", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW);
		ballot(option(vote, "Alex", 1), "Results Voter One");

		assertThatThrownBy(() -> results.results(executive.getId(), chess.getId(), vote.getId()))
				.isInstanceOf(VoteResultsNotReadyException.class);
	}

	@Test
	void turnoutIsBallotsOutOfEligibleMembers() {
		Vote vote = vote("results-turnout", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		VoteOption alex = option(vote, "Alex", 1);
		// Joined after the cut-off: a current member, but never eligible for this vote
		joined(new Membership(user("Results Late Joiner"), chess, MembershipStatus.ACTIVE, YESTERDAY,
				END_OF_YEAR));
		// Voted, then the membership ended before the close: still counted, so turnout can't pass 100%
		User leaver = user("Results Leaver");
		joined(new Membership(leaver, chess, MembershipStatus.ACTIVE, JAN, LAST_WEEK.plusSeconds(86_400)));
		ballotBy(alex, member);
		ballotBy(alex, leaver);

		VoteResultsResponse response = results.results(member.getId(), chess.getId(), vote.getId());

		// The executive and the member were eligible at the close, plus the leaver who voted
		assertThat(response.eligibleVoters()).isEqualTo(3L);
		assertThat(response.totalBallots()).isEqualTo(2);
		assertThat(response.turnout()).isCloseTo(2.0 / 3, within(0.0001));
		assertThat(response.eligibleCountedAt()).isEqualTo(NOW);
	}

	@Test
	void memberMustWaitUntilTheVoteCloses() {
		Vote vote = vote("results-early", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW);
		option(vote, "Alex", 1);

		assertThatThrownBy(() -> results.results(member.getId(), chess.getId(), vote.getId()))
				.isInstanceOf(VoteResultsNotReadyException.class);
	}

	@Test
	void nonMemberAndLapsedMemberAreRefused() {
		Vote vote = vote("results-private", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		User lapsed = user("Results Lapsed");
		joined(new Membership(lapsed, chess, MembershipStatus.ACTIVE, JAN, LAST_WEEK));

		assertThatThrownBy(() -> results.results(outsider.getId(), chess.getId(), vote.getId()))
				.isInstanceOf(NotSocietyMemberException.class);
		assertThatThrownBy(() -> results.results(lapsed.getId(), chess.getId(), vote.getId()))
				.isInstanceOf(NotSocietyMemberException.class);
	}

	@Test
	void memberWhoseTermHasNotStartedIsRefused() {
		Vote vote = vote("results-early-member", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		User early = user("Results Early Member");
		joined(new Membership(early, chess, MembershipStatus.ACTIVE, TOMORROW, END_OF_YEAR));

		assertThatThrownBy(() -> results.results(early.getId(), chess.getId(), vote.getId()))
				.isInstanceOf(NotSocietyMemberException.class);
	}

	@Test
	void eligibleCountStaysTheSameAfterMembershipsChange() {
		Vote vote = vote("results-fixed-count", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		ballotBy(option(vote, "Alex", 1), member);
		// Eligible when the vote closed, but didn't vote
		Membership abstainer = joined(new Membership(user("Results Abstainer"), chess,
				MembershipStatus.ACTIVE, JAN, END_OF_YEAR));
		assertThat(results.results(member.getId(), chess.getId(), vote.getId()).eligibleVoters()).isEqualTo(3L);

		// Renewing after the close moves joinedAt past the cut-off, which used to drop them from this vote
		abstainer.renew(NOW, END_OF_YEAR);
		memberships.saveAndFlush(abstainer);
		history.joined(abstainer);

		VoteResultsResponse response = results.results(member.getId(), chess.getId(), vote.getId());
		assertThat(response.eligibleVoters()).isEqualTo(3L);
		assertThat(response.turnout()).isCloseTo(1.0 / 3, within(0.0001));
	}

	@Test
	void memberWhoLapsedBeforeTheCloseIsNotCountedAfterRenewing() {
		Vote vote = vote("results-lapsed-renewer", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		option(vote, "Alex", 1);
		Membership lapsed = joined(new Membership(user("Results Lapsed Renewer"), chess, MembershipStatus.ACTIVE,
				JAN, LAST_WEEK));
		// Renewing keeps joinedAt, but they weren't a member when the vote closed
		lapsed.activateRenewal(END_OF_YEAR, java.util.UUID.randomUUID(), "results-lapsed-renewal", NOW);
		memberships.saveAndFlush(lapsed);
		history.renewed(lapsed, NOW, NOW);

		assertThat(results.results(member.getId(), chess.getId(), vote.getId()).eligibleVoters()).isEqualTo(2L);
	}

	@Test
	void closedVotesGetTheirEligibleCountSaved() {
		Vote closed = vote("results-snapshot-closed", chess, VoteStatus.OPEN, LAST_WEEK, YESTERDAY);
		Vote open = vote("results-snapshot-open", chess, VoteStatus.OPEN, YESTERDAY, TOMORROW);

		results.recordClosedVotes();

		assertThat(votes.findById(closed.getId()).orElseThrow().getEligibleVoters()).isEqualTo(2);
		assertThat(votes.findById(open.getId()).orElseThrow().getEligibleVoters()).isNull();
	}

	@Test
	void reopeningAVoteClearsItsSavedCount() {
		Vote vote = vote("results-reopened", chess, VoteStatus.OPEN, LAST_WEEK, YESTERDAY);
		option(vote, "Alex", 1);
		results.results(member.getId(), chess.getId(), vote.getId());
		Vote counted = votes.findById(vote.getId()).orElseThrow();
		assertThat(counted.getEligibleVoters()).isEqualTo(2);

		// An edit that moves the close time means a different group could vote, so the count starts again
		counted.revise(counted.getTitle(), counted.getDescription(), counted.getOpensAt(), TOMORROW,
				counted.getEligibilityCutoff());
		votes.saveAndFlush(counted);

		Vote reopened = votes.findById(vote.getId()).orElseThrow();
		assertThat(reopened.getEligibleVoters()).isNull();
		assertThat(reopened.getEligibleCountedAt()).isNull();

		for (boolean scheduled : new boolean[] {true, false}) {
			Vote pending = vote("results-pending-" + scheduled, chess, VoteStatus.OPEN, LAST_WEEK, YESTERDAY);
			option(pending, "Alex", 1);
			MembershipTermRepository interleaved = org.mockito.Mockito.mock(MembershipTermRepository.class,
					org.mockito.AdditionalAnswers.delegatesTo(terms));
			org.mockito.Mockito.doAnswer(invocation -> {
				// The capture already selected this vote; the edit commits before its count write.
				Vote editing = votes.findById(pending.getId()).orElseThrow();
				editing.revise(editing.getTitle(), editing.getDescription(), editing.getOpensAt(), TOMORROW,
						editing.getEligibilityCutoff());
				votes.saveAndFlush(editing);
				return terms.findCovering(invocation.getArgument(0), invocation.getArgument(1));
			}).when(interleaved).findCovering(org.mockito.ArgumentMatchers.eq(chess.getId()),
					org.mockito.ArgumentMatchers.any());
			VoteResultsService racing = new VoteResultsService(votes, options, tallies, memberships, interleaved,
					roles, participations, Clock.fixed(NOW, ZoneOffset.UTC));
			if (scheduled) {
				assertThat(racing.recordClosedVotes()).isZero();
			} else {
				assertThatThrownBy(() -> racing.results(member.getId(), chess.getId(), pending.getId()))
						.isInstanceOf(VoteResultsNotReadyException.class);
			}
			Vote edited = votes.findById(pending.getId()).orElseThrow();
			assertThat(edited.getEligibleVoters()).isNull();
			assertThat(edited.getEligibleCountedAt()).isNull();
		}
	}

	@Test
	void voteClosedBeforeCountsWereSavedShowsNoTurnout() {
		Vote vote = vote("results-unknown", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);
		ballotBy(option(vote, "Alex", 1), member);
		// What V14 does for votes that had already closed
		entityManager.flush();
		entityManager.createNativeQuery("UPDATE votes SET eligible_count_unknown = TRUE WHERE id = :id")
				.setParameter("id", vote.getId())
				.executeUpdate();
		entityManager.clear();

		VoteResultsResponse response = results.results(member.getId(), chess.getId(), vote.getId());

		assertThat(response.totalBallots()).isEqualTo(1);
		assertThat(response.eligibleVoters()).isNull();
		assertThat(response.turnout()).isNull();
		assertThat(response.eligibleCountedAt()).isNull();
		results.recordClosedVotes();
		assertThat(votes.findById(vote.getId()).orElseThrow().getEligibleVoters()).isNull();
	}

	@Test
	void savedCountIsWriteOnce() {
		Vote vote = vote("results-write-once", chess, VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);

		assertThat(votes.recordEligibleCount(vote.getId(), 5, NOW, vote.getStatus(), vote.getClosesAt(),
				vote.getEligibilityCutoff())).isEqualTo(1);
		assertThat(votes.recordEligibleCount(vote.getId(), 9, NOW, vote.getStatus(), vote.getClosesAt(),
				vote.getEligibilityCutoff())).isZero();

		Vote saved = votes.findById(vote.getId()).orElseThrow();
		assertThat(saved.getEligibleVoters()).isEqualTo(5);
		assertThat(saved.getEligibleCountedAt()).isEqualTo(NOW);
	}

	@Test
	void draftVoteAndAnotherSocietysVoteAreNotFound() {
		Vote draft = vote("results-draft", chess, VoteStatus.DRAFT, YESTERDAY, TOMORROW);
		Vote other = vote("results-other", society("Results Film Club"), VoteStatus.CLOSED, LAST_WEEK, YESTERDAY);

		assertThatThrownBy(() -> results.results(executive.getId(), chess.getId(), draft.getId()))
				.isInstanceOf(VoteNotFoundException.class);
		assertThatThrownBy(() -> results.results(executive.getId(), chess.getId(), other.getId()))
				.isInstanceOf(VoteNotFoundException.class);
	}

	// Saves the membership with its history, as approving an application would
	private Membership joined(Membership membership) {
		Membership saved = memberships.save(membership);
		history.joined(saved);
		return saved;
	}
}
