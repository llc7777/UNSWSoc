-- The eligible-voter count saved once a vote closes, so later membership changes can't move its turnout (H18CBANANA-28)
ALTER TABLE votes ADD COLUMN eligible_voters INTEGER;
ALTER TABLE votes ADD CONSTRAINT ck_vote_eligible_voters CHECK (eligible_voters IS NULL OR eligible_voters >= 0);
