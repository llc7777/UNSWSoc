-- H18CBANANA-21: when an executive last edited or cancelled an event, so registered students can see it
-- changed. Null for an event nobody has changed since it was created.
ALTER TABLE events ADD COLUMN changed_at TIMESTAMP(6) WITH TIME ZONE;
