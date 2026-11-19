package com.unswsoc.backend.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Optional;
import java.util.UUID;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipTerm;
import com.unswsoc.backend.entity.MembershipTermEnd;
import com.unswsoc.backend.repository.MembershipTermRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

class MembershipHistoryTests {

	private static final Instant JOINED = Instant.parse("2026-03-01T00:00:00Z");
	private static final Instant EXPIRES = Instant.parse("2027-01-01T00:00:00Z");

	private final MembershipTermRepository terms = mock(MembershipTermRepository.class);
	private final Membership membership = mock(Membership.class);
	private final UUID id = UUID.randomUUID();
	private MembershipHistory history;

	@BeforeEach
	void setUp() {
		history = new MembershipHistory(terms);
		when(membership.getId()).thenReturn(id);
		when(terms.findByMembershipIdAndEndedAtIsNull(id)).thenReturn(Optional.empty());
	}

	@Test
	void joiningStartsANewRun() {
		when(membership.getJoinedAt()).thenReturn(JOINED);
		when(membership.getExpiresAt()).thenReturn(EXPIRES);

		history.joined(membership);

		MembershipTerm saved = saved();
		assertThat(saved.getMemberSince()).isEqualTo(JOINED);
		assertThat(saved.getStartedAt()).isEqualTo(JOINED);
		assertThat(saved.getExpiresAt()).isEqualTo(EXPIRES);
		assertThat(saved.getEndedAt()).isNull();
	}

	@Test
	void rejoiningEndsTheOldTermAndStartsAFreshRun() {
		Instant oldStart = JOINED.minus(400, ChronoUnit.DAYS);
		MembershipTerm old = term(oldStart, oldStart, JOINED.minus(100, ChronoUnit.DAYS));
		when(terms.findByMembershipIdAndEndedAtIsNull(id)).thenReturn(Optional.of(old));
		when(membership.getJoinedAt()).thenReturn(JOINED);
		when(membership.getExpiresAt()).thenReturn(EXPIRES);

		history.joined(membership);

		assertThat(old.getEndReason()).isEqualTo(MembershipTermEnd.REJOINED);
		assertThat(old.getEndedAt()).isEqualTo(JOINED);
		verify(terms).saveAndFlush(old);
		assertThat(saved().getMemberSince()).isEqualTo(JOINED);
	}

	@Test
	void renewingBeforeExpiryKeepsMemberSince() {
		Instant since = JOINED.minus(400, ChronoUnit.DAYS);
		MembershipTerm old = term(since, JOINED, EXPIRES);
		Instant renewedAt = EXPIRES.minus(7, ChronoUnit.DAYS);
		Instant newExpiry = EXPIRES.plus(365, ChronoUnit.DAYS);
		when(terms.findByMembershipIdAndEndedAtIsNull(id)).thenReturn(Optional.of(old));
		when(membership.getExpiresAt()).thenReturn(newExpiry);

		history.renewed(membership, renewedAt, renewedAt);

		assertThat(old.getEndReason()).isEqualTo(MembershipTermEnd.RENEWED);
		assertThat(old.getEndedAt()).isEqualTo(renewedAt);
		MembershipTerm saved = saved();
		assertThat(saved.getMemberSince()).isEqualTo(since);
		assertThat(saved.getStartedAt()).isEqualTo(renewedAt);
		assertThat(saved.getExpiresAt()).isEqualTo(newExpiry);
	}

	@Test
	void renewingAfterALapseStartsANewRun() {
		MembershipTerm old = term(JOINED, JOINED, EXPIRES);
		Instant renewedAt = EXPIRES.plus(3, ChronoUnit.DAYS);
		when(terms.findByMembershipIdAndEndedAtIsNull(id)).thenReturn(Optional.of(old));
		when(membership.getExpiresAt()).thenReturn(EXPIRES.plus(365, ChronoUnit.DAYS));

		history.renewed(membership, renewedAt, renewedAt);

		assertThat(saved().getMemberSince()).isEqualTo(renewedAt);
	}

	@Test
	void renewalSentBeforeExpiryButConfirmedAfterKeepsMemberSince() {
		MembershipTerm old = term(JOINED, JOINED, EXPIRES);
		Instant sentAt = EXPIRES.minus(1, ChronoUnit.HOURS);
		Instant confirmedAt = EXPIRES.plus(1, ChronoUnit.HOURS);
		when(terms.findByMembershipIdAndEndedAtIsNull(id)).thenReturn(Optional.of(old));
		when(membership.getExpiresAt()).thenReturn(EXPIRES.plus(365, ChronoUnit.DAYS));

		history.renewed(membership, confirmedAt, sentAt);

		MembershipTerm saved = saved();
		assertThat(saved.getMemberSince()).isEqualTo(JOINED);
		// The new term still only starts at confirmation, so the gap itself isn't covered
		assertThat(saved.getStartedAt()).isEqualTo(confirmedAt);
	}

	@Test
	void revokingEndsTheOpenTermAtRevokedAt() {
		MembershipTerm open = term(JOINED, JOINED, EXPIRES);
		Instant revokedAt = JOINED.plus(30, ChronoUnit.DAYS);
		when(terms.findByMembershipIdAndEndedAtIsNull(id)).thenReturn(Optional.of(open));
		when(membership.getRevokedAt()).thenReturn(revokedAt);

		history.revoked(membership);

		assertThat(open.getEndReason()).isEqualTo(MembershipTermEnd.REVOKED);
		assertThat(open.getEndedAt()).isEqualTo(revokedAt);
		verify(terms, never()).save(any());
	}

	private MembershipTerm term(Instant since, Instant start, Instant expires) {
		return new MembershipTerm(membership, since, start, expires, start);
	}

	private MembershipTerm saved() {
		ArgumentCaptor<MembershipTerm> captor = ArgumentCaptor.forClass(MembershipTerm.class);
		verify(terms).save(captor.capture());
		return captor.getValue();
	}
}
