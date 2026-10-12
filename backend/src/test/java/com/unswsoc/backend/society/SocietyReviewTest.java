package com.unswsoc.backend.society;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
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
@Import(SocietyService.class)
class SocietyReviewTest {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	private static final long STUDENT = 10L;
	private static final long ADMIN = 1L;

	@TestConfiguration
	static class FixedClock {
		@Bean
		@Primary
		Clock clock() {
			return Clock.fixed(NOW, ZoneOffset.UTC);
		}
	}

	@Autowired
	private SocietyService service;

	@Autowired
	private SocietyRepository societies;

	private Society pending(String name, Instant requestedAt) {
		return societies.save(new Society(name, "About " + name, "Tech", STUDENT, requestedAt));
	}

	@Test
	void pendingListsOnlyPendingOldestFirst() {
		Society newer = pending("Newer Soc", NOW.minus(Duration.ofHours(1)));
		Society older = pending("Older Soc", NOW.minus(Duration.ofDays(2)));
		Society decided = pending("Decided Soc", NOW.minus(Duration.ofDays(3)));
		service.approve(ADMIN, decided.getId());

		assertThat(service.pending()).extracting(Society::getId).containsExactly(older.getId(), newer.getId());
	}

	@Test
	void approveActivatesAndRecordsAdmin() {
		Society society = pending("Robotics Soc", NOW);

		Society approved = service.approve(ADMIN, society.getId());

		assertThat(approved.getStatus()).isEqualTo(SocietyStatus.ACTIVE);
		assertThat(approved.getDecidedBy()).isEqualTo(ADMIN);
		assertThat(approved.getDecidedAt()).isEqualTo(NOW);
	}

	@Test
	void rejectStoresTrimmedReason() {
		Society society = pending("Robotics Soc", NOW);

		Society rejected = service.reject(ADMIN, society.getId(), "  Duplicate of RoboSoc ");

		assertThat(rejected.getStatus()).isEqualTo(SocietyStatus.REJECTED);
		assertThat(rejected.getRejectionReason()).isEqualTo("Duplicate of RoboSoc");
	}

	@Test
	void cannotDecideTwice() {
		Society society = pending("Robotics Soc", NOW);
		service.approve(ADMIN, society.getId());

		assertThatThrownBy(() -> service.reject(ADMIN, society.getId(), "Too late"))
				.isInstanceOf(SocietyAlreadyDecidedException.class);
	}

	@Test
	void unknownSocietyIsNotFound() {
		assertThatThrownBy(() -> service.approve(ADMIN, 999L))
				.isInstanceOf(SocietyNotFoundException.class);
	}
}
