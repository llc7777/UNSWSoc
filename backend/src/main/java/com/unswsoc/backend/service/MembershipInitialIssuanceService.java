package com.unswsoc.backend.service;

import java.util.Optional;
import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.repository.MembershipIssuanceAttemptRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Resolves trusted issuance metadata without accepting a wallet's claimed issuance identifier. */
@Service
public class MembershipInitialIssuanceService {
	private final MembershipIssuanceAttemptRepository attempts;

	public MembershipInitialIssuanceService(MembershipIssuanceAttemptRepository attempts) {
		this.attempts = attempts;
	}

	/** The caller must hold its membership lock before persisting this link or starting renewal. */
	@Transactional(readOnly = true)
	public Optional<ConfirmedMembershipIssuance> find(Membership membership) {
		var confirmed = attempts.findConfirmedInitialIssuances(membership.getId(),
				membership.getEffectiveCredentialReference(), membership.getJoinedAt(), membership.getExpiresAt());
		if (confirmed.size() != 1) {
			return Optional.empty();
		}
		var receipt = confirmed.getFirst();
		if (!receipt.getIssuanceId().matches("[A-Za-z0-9_-]{22}")) {
			return Optional.empty();
		}
		return Optional.of(new ConfirmedMembershipIssuance(receipt.getIssuanceId(), receipt.getIssuedAt()));
	}
}
