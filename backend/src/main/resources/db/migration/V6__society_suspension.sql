-- H18CBANANA-33: an admin suspends a society with a reason its executives can see, and can reactivate it.
ALTER TABLE societies ADD COLUMN suspension_reason VARCHAR(500);
ALTER TABLE societies ADD COLUMN suspended_at TIMESTAMP(6) WITH TIME ZONE;
UPDATE societies SET suspension_reason = 'Suspended before reasons were recorded', suspended_at = updated_at
    WHERE status = 'SUSPENDED';
-- A reason is only ever kept on a suspended society, and always together with when it happened.
ALTER TABLE societies ADD CONSTRAINT ck_society_suspension CHECK (
    (suspension_reason IS NULL OR status = 'SUSPENDED') AND ((suspension_reason IS NULL) = (suspended_at IS NULL))
);
