package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.UpdateVoteRequest;
import com.unswsoc.backend.dto.VoteOptionResponse;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VoteBallot;
import com.unswsoc.backend.entity.VoteOption;
import com.unswsoc.backend.entity.VoteParticipation;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.NotSocietyMemberException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.exception.VoteLockedException;
import com.unswsoc.backend.exception.VoteNotFoundException;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteBallotRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
import com.unswsoc.backend.repository.VoteParticipationRepository;
import com.unswsoc.backend.repository.VoteRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

@SpringBootTest(properties = "app.seed.enabled=false")
@ActiveProfiles("dev")
@Transactional
class VoteServiceTests {

	private static final Instant NOW = Instant.now().truncatedTo(ChronoUnit.SECONDS);
	private static final Instant OPENS = NOW.plus(1, ChronoUnit.DAYS);
	private static final Instant CLOSES = NOW.plus(3, ChronoUnit.DAYS);

	@Autowired
	private VoteService service;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository assignments;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private VoteRepository votes;

	@Autowired
	private VoteOptionRepository options;

	@Autowired
	private VoteBallotRepository ballots;

	@Autowired
	private VoteParticipationRepository participations;

	private Society robotics;
	private User executive;
	private User student;

	@BeforeEach
	void createSocietyWithExecutive() {
		robotics = societies.save(new Society("robotics", "Robotics Club", "We build robots", SocietyStatus.APPROVED));
		executive = users.save(new User("Vote Exec", "vote.exec@example.test", UserStatus.ACTIVE));
		student = users.save(new User("Vote Student", "vote.student@example.test", UserStatus.ACTIVE));
		Role role = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		assignments.save(new RoleAssignment(executive, role, robotics));
	}

	private CreateVoteRequest request(String title, Instant opens, Instant closes, Instant cutoff, List<String> options) {
		return new CreateVoteRequest(title, "AGM 2026", opens, closes, cutoff, options);
	}

	private CreateVoteRequest presidentVote() {
		return request("Who should be president?", OPENS, CLOSES, NOW, List.of(" Ada ", "Grace"));
	}

	private UpdateVoteRequest revised(List<String> labels) {
		return new UpdateVoteRequest("Who should be president in 2027?", "Revised", OPENS, CLOSES, NOW, labels);
	}

	private void castBallot(VoteResponse vote, User voter) {
		VoteOption option = options.findById(vote.options().get(0).optionId()).orElseThrow();
		participations.save(new VoteParticipation(option.getVote(), voter, null, vote.opensAt().plusSeconds(1)));
		ballots.save(new VoteBallot(option));
	}

	@Test
	void executiveCreatesOpenVoteWithOptionsInOrder() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(), presidentVote());

		assertEquals("Who should be president?", vote.title());
		assertEquals(VoteStatus.OPEN, vote.status());
		assertEquals(NOW, vote.eligibilityCutoff());
		assertEquals(List.of("Ada", "Grace"), vote.options().stream().map(VoteOptionResponse::label).toList());
		assertEquals(List.of(1, 2), vote.options().stream().map(VoteOptionResponse::position).toList());
	}

	@Test
	void studentCannotCreateVote() {
		assertThrows(NotSocietyExecutiveException.class,
				() -> service.create(student.getId(), robotics.getId(), presidentVote()));
	}

	@Test
	void executiveOfAnotherSocietyCannotCreateVote() {
		Society chess = societies.save(new Society("chess", "Chess Club", "We play chess", SocietyStatus.APPROVED));

		assertThrows(NotSocietyExecutiveException.class,
				() -> service.create(executive.getId(), chess.getId(), presidentVote()));
	}

	@Test
	void unknownSocietyIsNotFound() {
		assertThrows(SocietyNotFoundException.class,
				() -> service.create(executive.getId(), UUID.randomUUID(), presidentVote()));
	}

	@Test
	void voteMustCloseAfterItOpens() {
		assertThrows(InvalidVoteException.class, () -> service.create(executive.getId(), robotics.getId(),
				request("Motion", OPENS, OPENS, NOW, List.of("Yes", "No"))));
	}

	@Test
	void voteCannotCloseInThePast() {
		Instant past = NOW.minus(1, ChronoUnit.DAYS);

		assertThrows(InvalidVoteException.class, () -> service.create(executive.getId(), robotics.getId(),
				request("Motion", past.minus(1, ChronoUnit.DAYS), past, past.minus(2, ChronoUnit.DAYS),
						List.of("Yes", "No"))));
	}

	@Test
	void eligibilityCutoffCannotBeAfterOpening() {
		assertThrows(InvalidVoteException.class, () -> service.create(executive.getId(), robotics.getId(),
				request("Motion", OPENS, CLOSES, OPENS.plusSeconds(1), List.of("Yes", "No"))));
	}

	@Test
	void optionsMustBeDifferentIgnoringCase() {
		assertThrows(InvalidVoteException.class, () -> service.create(executive.getId(), robotics.getId(),
				request("Motion", OPENS, CLOSES, NOW, List.of("Yes", " yes"))));
	}

	@Test
	void sameTitleTwiceStillGetsItsOwnVote() {
		VoteResponse first = service.create(executive.getId(), robotics.getId(), presidentVote());
		VoteResponse second = service.create(executive.getId(), robotics.getId(), presidentVote());

		assertEquals(2, service.list(executive.getId(), robotics.getId()).size());
		assertNotEquals(first.voteId(), second.voteId());
	}

	@Test
	void listShowsNewestFirst() {
		service.create(executive.getId(), robotics.getId(), presidentVote());
		service.create(executive.getId(), robotics.getId(),
				request("Later motion", OPENS.plus(1, ChronoUnit.DAYS), CLOSES, NOW, List.of("Yes", "No")));

		assertEquals(List.of("Later motion", "Who should be president?"),
				service.list(executive.getId(), robotics.getId()).stream().map(VoteResponse::title).toList());
	}

	@Test
	void executiveEditsVoteAndReplacesOptions() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(), presidentVote());

		VoteResponse edited = service.update(executive.getId(), robotics.getId(), vote.voteId(),
				revised(List.of("Grace", "Linus", "Ada")));

		assertEquals("Who should be president in 2027?", edited.title());
		assertEquals(List.of("Grace", "Linus", "Ada"), edited.options().stream().map(VoteOptionResponse::label).toList());
		assertEquals(3, options.findAllByVoteIdOrderByPositionAsc(vote.voteId()).size());
	}

	@Test
	void voteIsLockedOnceSomeoneHasVoted() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(), presidentVote());
		castBallot(vote, student);

		assertThrows(VoteLockedException.class, () -> service.update(executive.getId(), robotics.getId(),
				vote.voteId(), revised(List.of("Grace", "Linus"))));
		assertEquals("Who should be president?", votes.findById(vote.voteId()).orElseThrow().getTitle());
	}

	@Test
	void studentCannotEditVote() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(), presidentVote());

		assertThrows(NotSocietyExecutiveException.class, () -> service.update(student.getId(), robotics.getId(),
				vote.voteId(), revised(List.of("Grace", "Linus"))));
	}

	@Test
	void voteFromAnotherSocietyIsNotFound() {
		Society chess = societies.save(new Society("chess", "Chess Club", "We play chess", SocietyStatus.APPROVED));
		Role role = roles.findById(RoleName.EXECUTIVE).orElseThrow();
		assignments.save(new RoleAssignment(executive, role, chess));
		VoteResponse chessVote = service.create(executive.getId(), chess.getId(), presidentVote());

		assertThrows(VoteNotFoundException.class, () -> service.update(executive.getId(), robotics.getId(),
				chessVote.voteId(), revised(List.of("Grace", "Linus"))));
	}

	@Test
	void editKeepsTheSameRules() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(), presidentVote());

		assertThrows(InvalidVoteException.class, () -> service.update(executive.getId(), robotics.getId(),
				vote.voteId(), revised(List.of("Grace", "grace"))));
	}

	@Test
	void activeMemberSeesVotesWithBallotCounts() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(), presidentVote());
		memberships.save(new Membership(student, robotics, MembershipStatus.ACTIVE, NOW.minus(30, ChronoUnit.DAYS),
				NOW.plus(30, ChronoUnit.DAYS)));
		castBallot(vote, student);

		List<VoteResponse> seen = service.list(student.getId(), robotics.getId());

		assertEquals(1, seen.size());
		assertEquals(1, seen.get(0).ballotCount());
	}

	@Test
	void nonMemberCannotSeeVotes() {
		service.create(executive.getId(), robotics.getId(), presidentVote());

		assertThrows(NotSocietyMemberException.class, () -> service.list(student.getId(), robotics.getId()));
	}

	@Test
	void revokedMemberCannotSeeVotes() {
		service.create(executive.getId(), robotics.getId(), presidentVote());
		memberships.save(new Membership(student, robotics, MembershipStatus.REVOKED, NOW.minus(30, ChronoUnit.DAYS),
				NOW.plus(30, ChronoUnit.DAYS)));

		assertThrows(NotSocietyMemberException.class, () -> service.list(student.getId(), robotics.getId()));
	}

	@Test
	void longTitlesStillFitTheSlugColumn() {
		String title = "Motion " + "a".repeat(143);
		VoteResponse first = service.create(executive.getId(), robotics.getId(),
				request(title, OPENS, CLOSES, NOW, List.of("Yes", "No")));
		VoteResponse second = service.create(executive.getId(), robotics.getId(),
				request(title, OPENS, CLOSES, NOW, List.of("Yes", "No")));

		String firstSlug = votes.findById(first.voteId()).orElseThrow().getSlug();
		String secondSlug = votes.findById(second.voteId()).orElseThrow().getSlug();
		assertTrue(firstSlug.length() <= 100);
		assertTrue(secondSlug.length() <= 100);
		assertNotEquals(firstSlug, secondSlug);
	}

	@Test
	void titleWithoutLettersOrNumbersGetsAReadableSlug() {
		VoteResponse vote = service.create(executive.getId(), robotics.getId(),
				request("???", OPENS, CLOSES, NOW, List.of("Yes", "No")));

		assertTrue(votes.findById(vote.voteId()).orElseThrow().getSlug().matches("robotics-vote-[0-9a-z]{6}"));
	}

	@Test
	void slugMakesRoomForLongSuffixes() {
		String base = "robotics-" + "a".repeat(120);

		assertEquals(100, VoteService.fit(base, "-1000").length());
		assertTrue(VoteService.fit(base, "-1000").endsWith("a-1000"));
		assertEquals(100, VoteService.fit(base, "-2").length());
		assertEquals("robotics-short-2", VoteService.fit("robotics-short", "-2"));
	}

	@Test
	void slugNeverEndsInADoubleDashWhenCut() {
		String base = "a".repeat(94) + "-" + "b".repeat(20);

		assertEquals("a".repeat(94) + "-1000", VoteService.fit(base, "-1000"));
	}

	@Test
	void expiredMemberCannotSeeVotes() {
		service.create(executive.getId(), robotics.getId(), presidentVote());
		memberships.save(new Membership(student, robotics, MembershipStatus.ACTIVE, NOW.minus(60, ChronoUnit.DAYS),
				NOW.minus(1, ChronoUnit.DAYS)));

		assertThrows(NotSocietyMemberException.class, () -> service.list(student.getId(), robotics.getId()));
	}

	@Test
	void memberWhoseTermHasNotStartedCannotSeeVotes() {
		service.create(executive.getId(), robotics.getId(), presidentVote());
		memberships.save(new Membership(student, robotics, MembershipStatus.ACTIVE, NOW.plus(1, ChronoUnit.DAYS),
				NOW.plus(60, ChronoUnit.DAYS)));

		assertThrows(NotSocietyMemberException.class, () -> service.list(student.getId(), robotics.getId()));
	}

	@Test
	void membershipTermStartsInclusivelyAndEndsExclusively() {
		Instant start = Instant.parse("2026-02-01T00:00:00Z");
		Instant end = Instant.parse("2026-12-31T12:59:59Z");
		Membership membership = new Membership(student, robotics, MembershipStatus.ACTIVE, start, end);

		assertFalse(VoteService.isCurrent(membership, start.minusNanos(1000)));
		assertTrue(VoteService.isCurrent(membership, start));
		assertTrue(VoteService.isCurrent(membership, end.minusNanos(1000)));
		assertFalse(VoteService.isCurrent(membership, end));
	}

	@Test
	void legacyMembershipWithoutExpiryStaysCurrent() {
		Membership membership = new Membership(student, robotics, MembershipStatus.ACTIVE, NOW.minus(400, ChronoUnit.DAYS),
				null);

		assertTrue(VoteService.isCurrent(membership, NOW));
	}
}
