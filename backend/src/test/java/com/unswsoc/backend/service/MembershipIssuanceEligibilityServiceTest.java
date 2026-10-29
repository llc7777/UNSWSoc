package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.ApplicationStatus;
import com.unswsoc.backend.entity.MembershipIssuanceJobStatus;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipIssuanceEligibilitySnapshot;
import com.unswsoc.backend.repository.MembershipIssuanceJobRepository;
import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

class MembershipIssuanceEligibilityServiceTest {

	private static final Instant NOW = Instant.parse("2026-10-27T08:00:00Z");
	private final MembershipIssuanceJobRepository jobs = mock(MembershipIssuanceJobRepository.class);
	private final MembershipIssuanceEligibilityService service = new MembershipIssuanceEligibilityService(jobs, Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	void databaseFailurePropagatesInsteadOfReportingEligibility() {
		UUID id = UUID.randomUUID();
		when(jobs.findEligibilitySnapshot(id)).thenThrow(new DataAccessResourceFailureException("Unavailable"));
		assertThatThrownBy(() -> service.check(id)).isInstanceOf(DataAccessResourceFailureException.class);
	}

	@Test
	void missingJobIdNeverQueriesTheDatabase() {
		assertThatThrownBy(() -> service.check(null)).isInstanceOf(NullPointerException.class);
		verifyNoInteractions(jobs);
	}

	@Test
	void anUnexpectedJobStateIsNeverEligible() {
		UUID id = UUID.randomUUID();
		when(jobs.findEligibilitySnapshot(id)).thenReturn(Optional.of(snapshot(null)));
		assertThat(service.check(id)).isEqualTo(MembershipIssuanceEligibility.JOB_NOT_WAITING);
	}

	@Test
	void snapshotStringRepresentationDoesNotExposeTermValues() {
		assertThat(snapshot(MembershipIssuanceJobStatus.WAITING_FOR_HOLDER).toString())
				.isEqualTo("MembershipIssuanceEligibilitySnapshot[redacted]");
	}

	private MembershipIssuanceEligibilitySnapshot snapshot(MembershipIssuanceJobStatus status) {
		return new MembershipIssuanceEligibilitySnapshot(status, ApplicationStatus.APPROVED, true,
				MembershipStatus.ACTIVE, UserStatus.ACTIVE, SocietyStatus.APPROVED,
				NOW.minusSeconds(3600), NOW.plusSeconds(3600), NOW.minusSeconds(3600), NOW.plusSeconds(3600));
	}
}
