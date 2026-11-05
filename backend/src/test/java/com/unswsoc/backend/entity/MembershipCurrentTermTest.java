package com.unswsoc.backend.entity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;

import org.junit.jupiter.api.Test;

/** The one rule for whether a membership counts as current, used by votes and executive assignment. */
class MembershipCurrentTermTest {

	private static final Instant START = Instant.parse("2026-02-01T00:00:00Z");
	private static final Instant END = Instant.parse("2026-12-31T12:59:59Z");

	private static Membership membership(MembershipStatus status, Instant joinedAt, Instant expiresAt) {
		return new Membership(new User("Member", "member@term.test", UserStatus.ACTIVE),
				new Society("term-club", "Term Club", "About", SocietyStatus.APPROVED), status, joinedAt, expiresAt);
	}

	@Test
	void termStartsInclusivelyAndEndsExclusively() {
		Membership term = membership(MembershipStatus.ACTIVE, START, END);

		assertFalse(term.isCurrentAt(START.minusNanos(1000)));
		assertTrue(term.isCurrentAt(START));
		assertTrue(term.isCurrentAt(END.minusNanos(1000)));
		assertFalse(term.isCurrentAt(END));
	}

	@Test
	void legacyMembershipWithoutExpiryStaysCurrent() {
		Membership legacy = membership(MembershipStatus.ACTIVE, START, null);

		assertTrue(legacy.isCurrentAt(START.plusSeconds(400L * 24 * 60 * 60)));
	}

	@Test
	void membershipThatIsNotActiveIsNeverCurrent() {
		assertFalse(membership(MembershipStatus.EXPIRED, START, END).isCurrentAt(START.plusSeconds(60)));
	}
}
