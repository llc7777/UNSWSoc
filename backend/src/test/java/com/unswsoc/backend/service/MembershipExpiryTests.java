package com.unswsoc.backend.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.entity.Society;
import com.unswsoc.backend.entity.SocietyStatus;
import com.unswsoc.backend.entity.User;
import com.unswsoc.backend.entity.UserStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import com.unswsoc.backend.repository.SocietyRepository;
import com.unswsoc.backend.repository.UserRepository;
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
@Import(MembershipExpiryService.class)
class MembershipExpiryTests {

	private static final Instant NOW = Instant.parse("2026-10-12T02:00:00Z");
	private static final Instant JAN = Instant.parse("2026-01-01T00:00:00Z");
	private static final Instant LAST_WEEK = Instant.parse("2026-10-05T02:00:00Z");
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
	private MembershipExpiryService expiry;

	@Autowired
	private MembershipRepository memberships;

	@Autowired
	private SocietyRepository societies;

	@Autowired
	private UserRepository users;

	private User student;

	@BeforeEach
	void createStudent() {
		student = users.save(new User("Expiry Student", "expiry.student@example.test", UserStatus.ACTIVE));
	}

	private Membership membership(String societyName, MembershipStatus status, Instant expiresAt) {
		Society society = societies.save(new Society(SocietyService.slugOf(societyName), societyName,
				"About " + societyName, SocietyStatus.APPROVED));
		return memberships.save(new Membership(student, society, status, JAN, expiresAt));
	}

	private MembershipStatus statusOf(Membership membership) {
		return memberships.findById(membership.getId()).orElseThrow().getStatus();
	}

	@Test
	void activeMembershipPastItsExpiryIsMarkedExpired() {
		Membership overdue = membership("Expiry Chess Club", MembershipStatus.ACTIVE, LAST_WEEK);

		expiry.expireOverdue();

		assertEquals(MembershipStatus.EXPIRED, statusOf(overdue));
	}

	@Test
	void membershipEndingExactlyNowIsMarkedExpired() {
		Membership endsNow = membership("Expiry Film Club", MembershipStatus.ACTIVE, NOW);

		expiry.expireOverdue();

		assertEquals(MembershipStatus.EXPIRED, statusOf(endsNow));
	}

	@Test
	void membershipsThatHaveNotEndedStayActive() {
		Membership future = membership("Expiry Coding Club", MembershipStatus.ACTIVE, END_OF_YEAR);
		Membership noExpiry = membership("Expiry Robotics Club", MembershipStatus.ACTIVE, null);

		expiry.expireOverdue();

		assertEquals(MembershipStatus.ACTIVE, statusOf(future));
		assertEquals(MembershipStatus.ACTIVE, statusOf(noExpiry));
	}

	@Test
	void revokedMembershipIsLeftRevoked() {
		Membership revoked = membership("Expiry Debating Club", MembershipStatus.REVOKED, LAST_WEEK);

		expiry.expireOverdue();

		assertEquals(MembershipStatus.REVOKED, statusOf(revoked));
	}

	@Test
	void runningTwiceChangesNothingTheSecondTime() {
		membership("Expiry Chess Club", MembershipStatus.ACTIVE, LAST_WEEK);

		expiry.expireOverdue();

		assertEquals(0, expiry.expireOverdue());
	}
}
