package com.unswsoc.backend.renewal;

import com.unswsoc.backend.entity.Membership;
import com.unswsoc.backend.entity.User;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.net.URI;
import java.nio.ByteBuffer;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.Objects;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

/** Durable renewal authorization and immutable native operation input; never contains a credential payload. */
@Entity
@Table(name = "membership_renewals")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class MembershipRenewal {
    private static final SecureRandom RANDOM = new SecureRandom();

    @Id
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "membership_id", nullable = false)
    private Membership membership;

    @Column(name = "source_expires_at", nullable = false)
    private Instant sourceExpiresAt;

    @Column(name = "source_credential_reference", nullable = false)
    private UUID sourceCredentialReference;

    @Column(name = "source_generation", nullable = false)
    private long sourceGeneration;

    @Column(name = "source_issuance_id", length = 200)
    private String sourceIssuanceId;

    @Column(name = "replacement_reference", nullable = false)
    private UUID replacementReference;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 32)
    private RenewalStatus status;

    @Column(name = "requested_at", nullable = false)
    private Instant requestedAt;

    @Column(name = "approval_required", nullable = false)
    private boolean approvalRequired;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "reviewed_by_id")
    private User reviewedBy;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "reason_code", length = 80)
    private String reasonCode;

    @Column(name = "rejection_reason", length = 500)
    private String rejectionReason;

    @Column(name = "valid_from")
    private Instant validFrom;

    @Column(name = "valid_until")
    private Instant validUntil;

    @Column(name = "offer_expires_at")
    private Instant offerExpiresAt;

    @Column(name = "configuration_fingerprint", length = 128)
    private String configurationFingerprint;

    @Column(name = "idempotency_key", length = 43)
    private String idempotencyKey;

    @Column(name = "provider_renewal_id", length = 200)
    private String providerRenewalId;

    @Column(name = "wallet_uri", length = 4096)
    private String walletUri;

    @Column(nullable = false)
    private boolean simulated;

    public MembershipRenewal(Membership membership, Instant requestedAt, boolean approvalRequired, boolean simulated) {
        this.id = UUID.randomUUID();
        this.membership = Objects.requireNonNull(membership, "membership");
        this.sourceExpiresAt = Objects.requireNonNull(membership.getExpiresAt(), "source expiry");
        this.sourceCredentialReference = Objects.requireNonNull(membership.getEffectiveCredentialReference(), "source reference");
        this.sourceGeneration = membership.getCredentialGeneration();
        this.sourceIssuanceId = membership.getCurrentIssuanceId();
        this.replacementReference = UUID.randomUUID();
        this.requestedAt = Objects.requireNonNull(requestedAt, "requestedAt");
        this.approvalRequired = approvalRequired;
        this.simulated = simulated;
        this.status = approvalRequired ? RenewalStatus.PENDING_APPROVAL : RenewalStatus.APPROVED;
    }

    public boolean matchesSource(Membership current) {
        return sourceExpiresAt.equals(current.getExpiresAt())
                && sourceCredentialReference.equals(current.getEffectiveCredentialReference())
                && sourceGeneration == current.getCredentialGeneration()
                && Objects.equals(sourceIssuanceId, current.getCurrentIssuanceId());
    }

    public void requireApproval() {
        approvalRequired = true;
        status = RenewalStatus.PENDING_APPROVAL;
    }

    public void approve(User reviewer, Instant now) {
        reviewedBy = Objects.requireNonNull(reviewer, "reviewer");
        reviewedAt = now;
        status = providerRenewalId == null ? RenewalStatus.APPROVED : RenewalStatus.OFFERED;
        reasonCode = null;
    }

    public void reject(User reviewer, Instant now, String reason) {
        reviewedBy = reviewer;
        reviewedAt = now;
        rejectionReason = reason;
        status = RenewalStatus.REJECTED;
        reasonCode = "REJECTED_BY_SOCIETY";
    }

    public void prepare(String fingerprint, Instant now) {
        if (validFrom == null) {
            validFrom = Instant.ofEpochSecond(now.getEpochSecond());
            validUntil = validFrom.plusSeconds(31_536_000);
            offerExpiresAt = validFrom.plusSeconds(600);
            configurationFingerprint = fingerprint;
            byte[] bytes = new byte[32];
            RANDOM.nextBytes(bytes);
            idempotencyKey = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        }
        status = RenewalStatus.DISPATCHING;
        reasonCode = null;
    }

    public MembershipRenewalProvider.Dispatch dispatch() {
        String predecessor = sourceIssuanceId == null && simulated ? Base64.getUrlEncoder().withoutPadding()
                .encodeToString(ByteBuffer.allocate(16).putLong(sourceCredentialReference.getMostSignificantBits())
                        .putLong(sourceCredentialReference.getLeastSignificantBits()).array()) : sourceIssuanceId;
        return new MembershipRenewalProvider.Dispatch(id, idempotencyKey, predecessor, replacementReference,
                membership.getSociety().getId(), validFrom, validUntil, offerExpiresAt, configurationFingerprint);
    }

    public void offered(MembershipRenewalProvider.Handoff handoff) {
        providerRenewalId = handoff.providerRenewalId();
        walletUri = handoff.walletUri().toString();
        status = RenewalStatus.OFFERED;
        reasonCode = null;
    }

    public void resumeOffer() {
        if (providerRenewalId != null && status.open() && status != RenewalStatus.PENDING_APPROVAL) {
            status = RenewalStatus.OFFERED;
            reasonCode = null;
        }
    }

    public void mark(RenewalStatus target, String reason) {
        status = target;
        reasonCode = reason;
        if (!target.open()) {
            walletUri = null;
        }
    }

    public URI ownedWalletUri() {
        return walletUri == null ? null : URI.create(walletUri);
    }

    @Override
    public String toString() {
        return "MembershipRenewal[status=" + status + "]";
    }
}
