-- H18CBANANA-28: the eligible-voter count saved once a vote closes, and when it was counted. Memberships have
-- no history, so a vote that had already closed before this keeps an unknown count instead of a rebuilt one.
ALTER TABLE votes ADD COLUMN eligible_voters INTEGER;
ALTER TABLE votes ADD COLUMN eligible_counted_at TIMESTAMP(6) WITH TIME ZONE;
ALTER TABLE votes ADD COLUMN eligible_count_unknown BOOLEAN NOT NULL DEFAULT FALSE;
UPDATE votes SET eligible_count_unknown = TRUE
    WHERE status = 'CLOSED' OR (status = 'OPEN' AND closes_at <= now());
ALTER TABLE votes ADD CONSTRAINT ck_vote_eligible_count CHECK (
    (eligible_voters IS NULL) = (eligible_counted_at IS NULL)
    AND (eligible_voters IS NULL OR eligible_voters >= 0)
    AND NOT (eligible_count_unknown AND eligible_voters IS NOT NULL));
