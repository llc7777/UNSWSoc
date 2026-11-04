-- Hold the lock across backfill and anonymization so no legacy write can slip between them.
LOCK TABLE vote_ballots IN ACCESS EXCLUSIVE MODE;

-- Eligibility and duplicate protection retain identity; anonymous choices do not.
CREATE TABLE vote_participations (
    id UUID PRIMARY KEY,
    vote_id UUID NOT NULL REFERENCES votes(id),
    user_id UUID NOT NULL REFERENCES users(id),
    verification_result_id UUID REFERENCES credential_verification_results(id),
    cast_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_vote_participation_vote_user UNIQUE (vote_id, user_id)
);

-- Independent IDs and shuffled insertion order avoid copying ballot identifiers or row order.
INSERT INTO vote_participations (id, vote_id, user_id, verification_result_id, cast_at)
SELECT gen_random_uuid(), vote_id, user_id, verification_result_id, cast_at
FROM vote_ballots
ORDER BY random();

-- Dropping identity columns also removes their foreign keys and the old vote/user unique key.
ALTER TABLE vote_ballots
    DROP COLUMN user_id,
    DROP COLUMN verification_result_id,
    DROP COLUMN cast_at;

-- Previously exposed ballot IDs must not identify choices after this upgrade.
UPDATE vote_ballots SET id = gen_random_uuid();
