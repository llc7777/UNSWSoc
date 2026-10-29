package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.VoteOptionResponse;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.VoteStatus;
import com.unswsoc.backend.exception.InvalidVoteException;
import com.unswsoc.backend.exception.NotSocietyExecutiveException;
import com.unswsoc.backend.exception.SocietyNotFoundException;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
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

		assertEquals(2, service.list(robotics.getId()).size());
		assertNotEquals(first.voteId(), second.voteId());
	}

	@Test
	void listShowsNewestFirst() {
		service.create(executive.getId(), robotics.getId(), presidentVote());
		service.create(executive.getId(), robotics.getId(),
				request("Later motion", OPENS.plus(1, ChronoUnit.DAYS), CLOSES, NOW, List.of("Yes", "No")));

		assertEquals(List.of("Later motion", "Who should be president?"),
				service.list(robotics.getId()).stream().map(VoteResponse::title).toList());
	}
}
