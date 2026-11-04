-- One row per credential check: when, what for, where, the outcome and why. Never claim values.
-- user_id, society_id and event_id are plain references with no foreign keys, so the log outlives the rows it
-- describes. The trigger makes the log append-only for every writer, not just the portal.
CREATE TABLE credential_check_log (
    id UUID PRIMARY KEY,
    checked_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    action VARCHAR(30) NOT NULL CHECK (action IN ('SIGN_IN', 'MEMBERSHIP_ELIGIBILITY', 'EVENT_CHECK_IN', 'VOTING_ELIGIBILITY')),
    result VARCHAR(10) NOT NULL CHECK (result IN ('PASSED', 'REFUSED')),
    reason VARCHAR(60) NOT NULL,
    user_id UUID,
    society_id UUID,
    event_id UUID,
    request_id VARCHAR(64)
);
CREATE INDEX idx_credential_check_log_time ON credential_check_log (checked_at DESC);
CREATE INDEX idx_credential_check_log_society ON credential_check_log (society_id, checked_at DESC);

CREATE FUNCTION credential_check_log_is_append_only() RETURNS trigger AS $$
BEGIN
    RAISE EXCEPTION 'credential_check_log is append-only' USING ERRCODE = '55000';
END;
$$ LANGUAGE plpgsql;

CREATE TRIGGER credential_check_log_no_change
    BEFORE UPDATE OR DELETE ON credential_check_log
    FOR EACH ROW EXECUTE FUNCTION credential_check_log_is_append_only();
CREATE TRIGGER credential_check_log_no_truncate
    BEFORE TRUNCATE ON credential_check_log
    FOR EACH STATEMENT EXECUTE FUNCTION credential_check_log_is_append_only();
