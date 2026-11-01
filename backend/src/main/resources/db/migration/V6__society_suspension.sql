-- H18CBANANA-33: an admin suspends a society with a reason its executives can see, and can reactivate it.
ALTER TABLE societies ADD COLUMN suspension_reason VARCHAR(500);
ALTER TABLE societies ADD COLUMN suspended_at TIMESTAMP(6) WITH TIME ZONE;
UPDATE societies SET suspension_reason = 'Suspended before reasons were recorded', suspended_at = updated_at
    WHERE status = 'SUSPENDED';
ALTER TABLE societies ADD CONSTRAINT ck_society_suspension CHECK (
    (status = 'SUSPENDED') = (suspension_reason IS NOT NULL AND suspended_at IS NOT NULL)
);
