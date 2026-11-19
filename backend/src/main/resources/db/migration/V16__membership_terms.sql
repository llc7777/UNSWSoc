-- H18CBANANA-70: one row per period of membership, never rewritten, so who was a member at a past vote cut-off or
-- close can be worked out exactly. member_since is the start of the continuous run: continuous renewal keeps it,
-- a lapse and rejoin starts a new one. A term covers [started_at, expires_at), cut short by ended_at.
CREATE TABLE membership_terms (
    id UUID PRIMARY KEY,
    membership_id UUID NOT NULL REFERENCES memberships(id) ON DELETE CASCADE,
    user_id UUID NOT NULL REFERENCES users(id),
    society_id UUID NOT NULL REFERENCES societies(id),
    member_since TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    started_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP(6) WITH TIME ZONE,
    ended_at TIMESTAMP(6) WITH TIME ZONE,
    end_reason VARCHAR(20) CHECK (end_reason IN ('REVOKED', 'RENEWED', 'REJOINED')),
    recorded_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT ck_membership_term_dates CHECK (
        member_since <= started_at AND (expires_at IS NULL OR expires_at > started_at)),
    CONSTRAINT ck_membership_term_end CHECK (
        (ended_at IS NULL) = (end_reason IS NULL) AND (ended_at IS NULL OR ended_at >= started_at))
);

-- At most one term per membership is still open; eligibility reads terms by society and time.
CREATE UNIQUE INDEX uk_membership_term_open ON membership_terms (membership_id) WHERE ended_at IS NULL;
CREATE INDEX idx_membership_term_society_start ON membership_terms (society_id, started_at);

-- Only an open term may be ended, once, and nothing else about it changes. A term is removed only with its
-- membership (the cascade runs after the membership row is gone); a direct delete is refused.
CREATE FUNCTION membership_terms_are_history() RETURNS trigger AS $$
BEGIN
    IF TG_OP = 'TRUNCATE' THEN
        RAISE EXCEPTION 'membership_terms is history: it cannot be truncated' USING ERRCODE = '55000';
    END IF;
    IF TG_OP = 'DELETE' THEN
        IF EXISTS (SELECT 1 FROM memberships WHERE id = OLD.membership_id) THEN
            RAISE EXCEPTION 'membership_terms is history: a term is only removed with its membership'
                USING ERRCODE = '55000';
        END IF;
        RETURN OLD;
    END IF;
    IF OLD.ended_at IS NOT NULL OR NEW.ended_at IS NULL
            OR NEW.id <> OLD.id OR NEW.membership_id <> OLD.membership_id OR NEW.user_id <> OLD.user_id
            OR NEW.society_id <> OLD.society_id OR NEW.member_since <> OLD.member_since
            OR NEW.started_at <> OLD.started_at OR NEW.expires_at IS DISTINCT FROM OLD.expires_at
            OR NEW.recorded_at <> OLD.recorded_at THEN
        RAISE EXCEPTION 'membership_terms is history: a term can only be ended, once' USING ERRCODE = '55000';
    END IF;
    RETURN NEW;
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER membership_terms_no_rewrite
    BEFORE UPDATE OR DELETE ON membership_terms
    FOR EACH ROW EXECUTE FUNCTION membership_terms_are_history();
CREATE TRIGGER membership_terms_no_truncate
    BEFORE TRUNCATE ON membership_terms
    FOR EACH STATEMENT EXECUTE FUNCTION membership_terms_are_history();

-- Backfill: each membership's current row already describes its current continuous run, because continuous
-- renewal keeps joined_at and rejoining resets it. Earlier runs were overwritten and stay unknown. A revoked
-- membership with no recorded revocation time is treated as ended now, so it never counts from here on.
INSERT INTO membership_terms (id, membership_id, user_id, society_id, member_since, started_at, expires_at,
                              ended_at, end_reason, recorded_at)
SELECT gen_random_uuid(), m.id, m.user_id, m.society_id, m.joined_at, m.joined_at, m.expires_at,
       CASE WHEN m.status = 'REVOKED' THEN GREATEST(COALESCE(m.revoked_at, now()), m.joined_at) END,
       CASE WHEN m.status = 'REVOKED' THEN 'REVOKED' END,
       now()
FROM memberships m;

-- From when the history is complete. Votes that closed before this have no exact eligible count.
CREATE TABLE membership_history (
    id SMALLINT PRIMARY KEY CHECK (id = 1),
    complete_from TIMESTAMP(6) WITH TIME ZONE NOT NULL
);
INSERT INTO membership_history (id, complete_from) VALUES (1, now());
