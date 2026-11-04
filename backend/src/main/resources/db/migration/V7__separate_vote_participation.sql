-- Hold the lock across backfill and anonymization so no legacy write can slip between them.
LOCK TABLE vote_ballots IN ACCESS EXCLUSIVE MODE;

-- Eligibility and duplicate protection retain identity and proof, but no cast timestamp or choice.
CREATE TABLE vote_participations (
    id UUID PRIMARY KEY,
    vote_id UUID NOT NULL REFERENCES votes(id),
    user_id UUID NOT NULL REFERENCES users(id),
    verification_result_id UUID REFERENCES credential_verification_results(id),
    CONSTRAINT uk_vote_participation_vote_user UNIQUE (vote_id, user_id)
);

-- Independent IDs and shuffled insertion avoid copying ballot identifiers or insertion order.
INSERT INTO vote_participations (id, vote_id, user_id, verification_result_id)
SELECT gen_random_uuid(), vote_id, user_id, verification_result_id
FROM vote_ballots
ORDER BY random();

-- A separate heap avoids retaining old ballot tuple locations or identifiers.
CREATE TABLE vote_ballots_anonymous (
    id UUID PRIMARY KEY,
    vote_id UUID NOT NULL REFERENCES votes(id),
    option_id UUID NOT NULL,
    CONSTRAINT fk_vote_ballot_option FOREIGN KEY (option_id, vote_id) REFERENCES vote_options(id, vote_id)
);

INSERT INTO vote_ballots_anonymous (id, vote_id, option_id)
SELECT gen_random_uuid(), vote_id, option_id
FROM vote_ballots
ORDER BY random();

-- Refuse unexpected dependencies instead of deleting them through CASCADE.
DROP TABLE vote_ballots;
ALTER TABLE vote_ballots_anonymous RENAME TO vote_ballots;
ALTER TABLE vote_ballots RENAME CONSTRAINT vote_ballots_anonymous_pkey TO vote_ballots_pkey;
ALTER TABLE vote_ballots RENAME CONSTRAINT vote_ballots_anonymous_vote_id_fkey TO vote_ballots_vote_id_fkey;

-- Preserve efficient vote tallies after removing the old vote/user unique index.
CREATE INDEX idx_vote_ballot_vote_option ON vote_ballots (vote_id, option_id);
