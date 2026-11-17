package com.unswsoc.backend.service;

import java.time.Instant;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.MembershipTerm;
import com.unswsoc.backend.entity.MembershipTermEnd;
import com.unswsoc.backend.repository.MembershipTermRepository;
import org.springframework.stereotype.Service;

// Adds a membership term whenever a membership starts, renews or ends, so past eligibility can be checked
@Service
public class MembershipHistory {

	private final MembershipTermRepository terms;

	public MembershipHistory(MembershipTermRepository terms) {
		this.terms = terms;
	}

	// New membership or rejoin: a fresh continuous run starting at joinedAt
	public void joined(Membership membership) {
		Instant at = membership.getJoinedAt();
		endOpen(membership, MembershipTermEnd.REJOINED, at);
		terms.save(new MembershipTerm(membership, at, at, membership.getExpiresAt(), at));
	}

	// Renewal keeps member_since only if the old term still covered this moment, otherwise it's a gap
	public void renewed(Membership membership, Instant at) {
		MembershipTerm open = terms.findByMembershipIdAndEndedAtIsNull(membership.getId()).orElse(null);
		Instant since = open != null && open.covers(at) ? open.getMemberSince() : at;
		endOpen(membership, MembershipTermEnd.RENEWED, at);
		terms.save(new MembershipTerm(membership, since, at, membership.getExpiresAt(), at));
	}

	// Whether the continuous run they're in at that moment started by the cut-off
	public boolean memberSinceBy(Membership membership, Instant at, Instant cutoff) {
		return terms.findAllByMembershipIdOrderByStartedAtAsc(membership.getId()).stream()
				.filter(term -> term.covers(at))
				.anyMatch(term -> !term.getMemberSince().isAfter(cutoff));
	}

	public void revoked(Membership membership) {
		endOpen(membership, MembershipTermEnd.REVOKED, membership.getRevokedAt());
	}

	// Flushed straight away so the open-term unique index is free before the next term is saved
	private void endOpen(Membership membership, MembershipTermEnd reason, Instant at) {
		terms.findByMembershipIdAndEndedAtIsNull(membership.getId()).ifPresent(term -> {
			term.end(reason, at);
			terms.saveAndFlush(term);
		});
	}
}
