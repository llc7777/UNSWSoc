package com.unswsoc.backend.entity;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.UUID;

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

	@Test
	void rejoiningAfterRevocationClearsTheAuditAndRotatesThePreviousCredential() {
		Membership term = membership(MembershipStatus.ACTIVE, START, END);
		UUID previousCredential = UUID.randomUUID();
		Instant replacementExpiry = END.plusSeconds(365L * 24 * 60 * 60);
		term.linkInitialIssuance("initial-issuance", START);
		term.activateRenewal(replacementExpiry, previousCredential, "replacement-issuance", START.plusSeconds(60));
		User executive = new User("Executive", "executive@term.test", UserStatus.ACTIVE);
		Instant revokedAt = START.plusSeconds(120);
		term.revoke(executive, " Membership revoked ", revokedAt);
		assertFalse(term.isCurrentAt(revokedAt));
		assertEquals("Membership revoked", term.getRevocationReason());

		Instant rejoinedAt = START.plusSeconds(180);
		term.renew(rejoinedAt, replacementExpiry);

		assertEquals(MembershipStatus.ACTIVE, term.getStatus());
		assertNull(term.getRevokedAt());
		assertNull(term.getRevokedBy());
		assertNull(term.getRevocationReason());
		assertNotEquals(previousCredential, term.getEffectiveCredentialReference());
		assertNull(term.getCurrentIssuanceId());
		assertEquals(2, term.getCredentialGeneration());
		assertEquals(rejoinedAt, term.getCredentialActivatedAt());
		assertEquals(rejoinedAt, term.getJoinedAt());
		assertFalse(term.isCurrentAt(rejoinedAt.minusNanos(1)));
		assertTrue(term.isCurrentAt(rejoinedAt));
	}
}
