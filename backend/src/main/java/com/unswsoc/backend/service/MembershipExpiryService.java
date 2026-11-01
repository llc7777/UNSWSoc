package com.unswsoc.backend.service;

import java.time.Clock;

import com.unswsoc.backend.entity.MembershipStatus;
import com.unswsoc.backend.repository.MembershipRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Marks memberships as expired once their end date passes (H18CBANANA-30).
 * Safe to run on several backends at once: a membership that is already expired is not changed again.
 * Set MEMBERSHIP_EXPIRY_ENABLED=false to switch it off.
 */
@ConditionalOnProperty(name = "unswsoc.membership-expiry.enabled", havingValue = "true", matchIfMissing = true)
@Service
public class MembershipExpiryService {

	private static final Logger log = LoggerFactory.getLogger(MembershipExpiryService.class);

	private final MembershipRepository memberships;
	private final Clock clock;

	public MembershipExpiryService(MembershipRepository memberships, Clock clock) {
		this.memberships = memberships;
		this.clock = clock;
	}

	/** Returns how many memberships were expired by this run. */
	@Scheduled(initialDelayString = "${unswsoc.membership-expiry.initial-delay}",
			fixedDelayString = "${unswsoc.membership-expiry.interval}")
	@Transactional
	public int expireOverdue() {
		int expired = memberships.expireOverdue(MembershipStatus.ACTIVE, MembershipStatus.EXPIRED, clock.instant());
		if (expired > 0) {
			log.info("Marked {} overdue memberships as expired", expired);
		}
		return expired;
	}
}
