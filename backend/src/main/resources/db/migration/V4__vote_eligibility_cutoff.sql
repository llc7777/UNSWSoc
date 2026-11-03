-- H18CBANANA-26: who may vote is fixed by membership at the cut-off, which must be on or before opening.
-- Existing votes take their opening time, so no member eligible at opening loses their vote.
ALTER TABLE votes ADD COLUMN eligibility_cutoff TIMESTAMP(6) WITH TIME ZONE;
UPDATE votes SET eligibility_cutoff = opens_at WHERE eligibility_cutoff IS NULL;
ALTER TABLE votes ALTER COLUMN eligibility_cutoff SET NOT NULL;
ALTER TABLE votes ADD CONSTRAINT ck_vote_eligibility_cutoff CHECK (eligibility_cutoff <= opens_at);
