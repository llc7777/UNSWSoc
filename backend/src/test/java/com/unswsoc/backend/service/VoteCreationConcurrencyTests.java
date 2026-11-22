package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.TimeUnit;

import com.unswsoc.backend.dto.CreateVoteRequest;
import com.unswsoc.backend.dto.VoteResponse;
import com.unswsoc.backend.config.AccessPolicy;
import com.unswsoc.backend.entity.Role;
import com.unswsoc.backend.entity.RoleAssignment;
import com.unswsoc.backend.entity.RoleName;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.entity.Vote;
import com.unswsoc.backend.repository.RoleAssignmentRepository;
import com.unswsoc.backend.repository.RoleRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
import com.unswsoc.backend.repository.VoteOptionRepository;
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

/** Two executives creating the same vote at the same moment, in real overlapping transactions. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({VoteService.class, AccessPolicy.class})
class VoteCreationConcurrencyTests {

	@TestConfiguration
	static class SystemClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.systemUTC();
		}
	}

	@Autowired
	private VoteService service;

	@Autowired
	private UserRepository users;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private RoleRepository roles;

	@Autowired
	private RoleAssignmentRepository roleAssignments;

	@Autowired
	private VoteRepository votes;

	@Autowired
	private VoteOptionRepository options;

	private Society society;
	private User first;
	private User second;

	@BeforeEach
	void societyWithTwoExecutives() {
		Role executive = roles.findById(RoleName.EXECUTIVE).orElseGet(() -> roles.save(new Role(RoleName.EXECUTIVE)));
		society = societies.save(new Society("race-debating", "Race Debating", "About", SocietyStatus.APPROVED));
		first = users.save(new User("First Exec", "first.exec@race.test", UserStatus.ACTIVE));
		second = users.save(new User("Second Exec", "second.exec@race.test", UserStatus.ACTIVE));
		roleAssignments.save(new RoleAssignment(first, executive, society, "President"));
		roleAssignments.save(new RoleAssignment(second, executive, society, "Secretary"));
	}

	@AfterEach
	void cleanUp() {
		List<Vote> created = votes.findAllBySocietyId(society.getId());
		created.forEach(vote -> options.deleteAll(options.findAllByVoteIdOrderByPositionAsc(vote.getId())));
		votes.deleteAll(created);
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(first.getId()));
		roleAssignments.deleteAll(roleAssignments.findAllByUserId(second.getId()));
		societies.delete(society);
		users.deleteAll(List.of(first, second));
	}

	@Test
	void simultaneousVotesWithTheSameTitleBothSave() throws Exception {
		Instant now = Instant.now();
		CreateVoteRequest agm = new CreateVoteRequest("AGM president", "", now.plus(1, ChronoUnit.DAYS),
				now.plus(3, ChronoUnit.DAYS), now, List.of("Ada", "Grace"));
		CyclicBarrier together = new CyclicBarrier(2);

		CompletableFuture<VoteResponse> a = CompletableFuture.supplyAsync(() -> {
			await(together);
			return service.create(first.getId(), society.getId(), agm);
		});
		CompletableFuture<VoteResponse> b = CompletableFuture.supplyAsync(() -> {
			await(together);
			return service.create(second.getId(), society.getId(), agm);
		});

		assertThat(a.get(10, TimeUnit.SECONDS).voteId()).isNotEqualTo(b.get(10, TimeUnit.SECONDS).voteId());
		List<String> slugs = votes.findAllBySocietyId(society.getId()).stream().map(Vote::getSlug).toList();
		assertThat(slugs).hasSize(2).doesNotHaveDuplicates()
				.allMatch(slug -> slug.matches("race-debating-agm-president-[0-9a-z]{6}"));
	}

	private static void await(CyclicBarrier barrier) {
		try {
			barrier.await(10, TimeUnit.SECONDS);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}
}
