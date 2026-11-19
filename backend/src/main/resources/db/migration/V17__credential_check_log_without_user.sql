-- H18CBANANA-71: the client asked for no personal details in the credential check log. The user id could be joined
-- to the users table, and for voting checks it showed who voted. The log keeps when, what for, society, event,
-- the result and the reason.
-- This one-off migration is the only authorised change to existing entries: it clears the column the append-only
-- trigger would otherwise protect, puts the trigger back, then drops the column. Old row versions stay in the
-- table's storage until PostgreSQL vacuums it, and in any backup taken before this ran.
ALTER TABLE credential_check_log DISABLE TRIGGER credential_check_log_no_change;
UPDATE credential_check_log SET user_id = NULL WHERE user_id IS NOT NULL;
ALTER TABLE credential_check_log ENABLE TRIGGER credential_check_log_no_change;
ALTER TABLE credential_check_log DROP COLUMN user_id;
