-- Who revoked a membership, when, and why. Set together by the revoke action and cleared if the member is
-- later approved again. Rows revoked before this migration have no record, so nothing requires one for REVOKED.
ALTER TABLE memberships
    ADD COLUMN revoked_at TIMESTAMP(6) WITH TIME ZONE,
    ADD COLUMN revoked_by_id UUID REFERENCES users(id),
    ADD COLUMN revocation_reason VARCHAR(500);

ALTER TABLE memberships ADD CONSTRAINT ck_membership_revocation_record CHECK (
    (revoked_at IS NULL) = (revoked_by_id IS NULL)
    AND (revocation_reason IS NULL OR revocation_reason !~ '^\s*$')
    AND (revocation_reason IS NULL OR revoked_at IS NOT NULL)
    AND (revoked_at IS NULL OR status = 'REVOKED'));
