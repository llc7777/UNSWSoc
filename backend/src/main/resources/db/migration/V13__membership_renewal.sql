ALTER TABLE memberships ADD COLUMN credential_reference UUID;
ALTER TABLE memberships ADD COLUMN current_issuance_id VARCHAR(200);
ALTER TABLE memberships ADD COLUMN credential_activated_at TIMESTAMP(6) WITH TIME ZONE;
ALTER TABLE memberships ADD COLUMN credential_generation BIGINT NOT NULL DEFAULT 0;
CREATE UNIQUE INDEX uk_membership_credential_reference ON memberships ((COALESCE(credential_reference, id)));
CREATE UNIQUE INDEX uk_membership_current_issuance ON memberships (current_issuance_id) WHERE current_issuance_id IS NOT NULL;
ALTER TABLE societies ADD COLUMN renewal_enabled BOOLEAN NOT NULL DEFAULT TRUE;
ALTER TABLE societies ADD COLUMN renewal_window_days INTEGER NOT NULL DEFAULT 30 CHECK (renewal_window_days BETWEEN 1 AND 365);
ALTER TABLE societies ADD COLUMN renewal_approval_required BOOLEAN NOT NULL DEFAULT TRUE;

CREATE TABLE membership_renewals (
    id UUID PRIMARY KEY,
    membership_id UUID NOT NULL REFERENCES memberships(id),
    source_expires_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    source_credential_reference UUID NOT NULL,
    source_generation BIGINT NOT NULL,
    source_issuance_id VARCHAR(200),
    replacement_reference UUID NOT NULL UNIQUE,
    status VARCHAR(32) NOT NULL CHECK (status IN ('PENDING_APPROVAL','APPROVED','DISPATCHING','OFFERED','ISSUED','REJECTED','FAILED','EXPIRED','UNCERTAIN')),
    requested_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    approval_required BOOLEAN NOT NULL,
    reviewed_by_id UUID REFERENCES users(id),
    reviewed_at TIMESTAMP(6) WITH TIME ZONE,
    reason_code VARCHAR(80),
    rejection_reason VARCHAR(500),
    valid_from TIMESTAMP(6) WITH TIME ZONE,
    valid_until TIMESTAMP(6) WITH TIME ZONE,
    offer_expires_at TIMESTAMP(6) WITH TIME ZONE,
    configuration_fingerprint VARCHAR(128),
    idempotency_key VARCHAR(43),
    provider_renewal_id VARCHAR(200),
    wallet_uri VARCHAR(4096),
    simulated BOOLEAN NOT NULL,
    CONSTRAINT ck_renewal_term CHECK (valid_from IS NULL OR
        (valid_until > source_expires_at AND valid_until > valid_from AND offer_expires_at > valid_from
         AND offer_expires_at <= valid_until AND configuration_fingerprint IS NOT NULL AND idempotency_key IS NOT NULL))
);
CREATE UNIQUE INDEX uk_renewal_open_membership ON membership_renewals(membership_id)
    WHERE status IN ('PENDING_APPROVAL','APPROVED','DISPATCHING','OFFERED','UNCERTAIN');
CREATE UNIQUE INDEX uk_renewal_provider ON membership_renewals(provider_renewal_id) WHERE provider_renewal_id IS NOT NULL;
CREATE INDEX idx_renewal_membership_requested ON membership_renewals(membership_id, requested_at DESC);
