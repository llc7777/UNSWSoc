package com.unswsoc.backend.society;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Clock;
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
class SocietyServiceTest {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	private static final long STUDENT = 10L;
	private static final long OTHER_STUDENT = 11L;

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

	private Society request(long studentId, String name) {
		return service.request(studentId, new SocietyRequestBody(name, "We build robots", "Tech"));
	}

	@Test
	void requestStartsPendingAndRecordsRequester() {
		Society society = request(STUDENT, "  Robotics Soc ");

		assertThat(society.getName()).isEqualTo("Robotics Soc");
		assertThat(society.getStatus()).isEqualTo(SocietyStatus.PENDING);
		assertThat(society.getRequestedBy()).isEqualTo(STUDENT);
		assertThat(society.getRequestedAt()).isEqualTo(NOW);
	}

	@Test
	void duplicateNameIgnoringCaseIsRefused() {
		request(STUDENT, "Robotics Soc");

		assertThatThrownBy(() -> request(OTHER_STUDENT, "robotics soc"))
				.isInstanceOf(SocietyNameTakenException.class);
	}

	@Test
	void studentSeesOnlyTheirOwnRequests() {
		Society mine = request(STUDENT, "Robotics Soc");
		request(OTHER_STUDENT, "Chess Soc");

		assertThat(service.requestsBy(STUDENT)).extracting(Society::getId).containsExactly(mine.getId());
	}
}
