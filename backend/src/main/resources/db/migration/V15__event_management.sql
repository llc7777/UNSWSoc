-- H18CBANANA-21: executives create, edit and cancel events. V15 by team agreement: V8 to V14 are taken by other MRs.

-- Every event has a capacity and says who may register. Existing events were members-only demos, so they
-- keep that with a capacity of 50.
ALTER TABLE events ADD COLUMN capacity INTEGER;
UPDATE events SET capacity = 50 WHERE capacity IS NULL;
ALTER TABLE events ALTER COLUMN capacity SET NOT NULL;
ALTER TABLE events ADD CONSTRAINT ck_event_capacity CHECK (capacity > 0);

ALTER TABLE events ADD COLUMN eligibility VARCHAR(20);
UPDATE events SET eligibility = 'MEMBERS_ONLY' WHERE eligibility IS NULL;
ALTER TABLE events ALTER COLUMN eligibility SET NOT NULL;
ALTER TABLE events ADD CONSTRAINT ck_event_eligibility CHECK (eligibility IN ('MEMBERS_ONLY', 'ALL_STUDENTS'));

-- When an executive last edited or cancelled the event, so registered students can see it changed. Null for
-- an event nobody has changed since it was created.
ALTER TABLE events ADD COLUMN changed_at TIMESTAMP(6) WITH TIME ZONE;
