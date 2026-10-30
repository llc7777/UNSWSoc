package com.unswsoc.backend.entity;

import java.time.Instant;
import java.util.UUID;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import com.unswsoc.backend.vc.MembershipCredentialOffer;
import com.unswsoc.backend.vc.MembershipIssuanceRequest;
import com.unswsoc.backend.vc.MembershipIssuanceResult;

/** A committed sending marker prevents duplicate offers after a crash or ambiguous response. */
@Entity
@Table(name = "membership_issuance_attempts")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MembershipIssuanceAttempt {
	@Id
	private UUID id;
	@Column(nullable = false)
	private UUID jobId;
	@Column(nullable = false)
	private int attemptNumber;
	@Column(nullable = false, length = 20)
	private String state;
	@Column(nullable = false)
	private boolean simulated;
	@Column(nullable = false)
	private Instant startedAt;
	@Column(nullable = false)
	private Instant offerExpiresAt;
	@Column(nullable = false)
	private String configurationId;
	@Column(nullable = false, length = 43)
	private String recipientThumbprint;
	@Column(length = 100)
	private String issuanceId;
	@Column(length = 4096)
	private String walletUri;
	@Column(length = 2048)
	private String credentialId;
	@Column(length = 64)
	private String reasonCode;

	public MembershipIssuanceAttempt(UUID jobId, int number, MembershipIssuanceRequest request,
			boolean simulated, Instant now) {
		this.id = request.operationId();
		this.jobId = jobId;
		this.attemptNumber = number;
		this.configurationId = request.configurationId();
		this.recipientThumbprint = request.recipientJwkThumbprint();
		this.offerExpiresAt = request.offerExpiresAt();
		this.simulated = simulated;
		this.startedAt = now;
		this.state = "SENDING";
	}

	public void offered(MembershipCredentialOffer offer) {
		issuanceId = offer.issuanceId();
		walletUri = offer.walletUri().toString();
		offerExpiresAt = offer.expiresAt();
		state = "OFFERED";
	}

	public void uncertain() {
		state = "UNCERTAIN";
		reasonCode = "OUTCOME_UNCERTAIN";
		walletUri = null;
	}

	public void cancelled() {
		state = "FAILED";
		reasonCode = "MEMBERSHIP_NOT_ELIGIBLE";
	}

	public void apply(MembershipIssuanceResult result) {
		if (result.status() == com.unswsoc.backend.vc.MembershipIssuanceStatus.PENDING) {
			return;
		}
		if ("ISSUANCE_NOT_FOUND".equals(result.reasonCode())) {
			uncertain();
			return;
		}
		state = result.status().name();
		credentialId = result.credentialId() == null ? null : result.credentialId().toString();
		reasonCode = result.reasonCode();
		walletUri = null;
	}
}
