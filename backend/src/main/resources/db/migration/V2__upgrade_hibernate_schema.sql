-- The explicit legacy preflight accepts only known nullable additions and this table's absence.
ALTER TABLE users ADD COLUMN IF NOT EXISTS student_id VARCHAR(20);
CREATE UNIQUE INDEX IF NOT EXISTS uk_user_student_id ON users (student_id);

ALTER TABLE societies ADD COLUMN IF NOT EXISTS category VARCHAR(20);
ALTER TABLE societies ADD COLUMN IF NOT EXISTS requested_by_id UUID REFERENCES users(id);
ALTER TABLE societies ADD COLUMN IF NOT EXISTS reviewed_by_id UUID REFERENCES users(id);
ALTER TABLE societies ADD COLUMN IF NOT EXISTS rejection_reason VARCHAR(500);
CREATE INDEX IF NOT EXISTS idx_society_status_name ON societies (status, name);
ALTER TABLE role_assignments ADD COLUMN IF NOT EXISTS title VARCHAR(50);

DO $$
BEGIN
    IF NOT EXISTS (SELECT 1 FROM pg_constraint
        WHERE conrelid = 'societies'::regclass AND contype = 'c'
            AND conkey = ARRAY[(SELECT attnum FROM pg_attribute
                WHERE attrelid = 'societies'::regclass AND attname = 'category')]::smallint[]) THEN
        ALTER TABLE societies ADD CONSTRAINT ck_society_category CHECK (
            category IN ('FACULTY', 'CULTURAL', 'FAITH', 'SPECIAL_INTEREST', 'SOCIAL_JUSTICE', 'SPORT'));
    END IF;
END $$;

-- Hibernate's old status CHECK can survive ddl-auto=update and reject newly supported values.
DO $$
DECLARE old_check RECORD;
BEGIN
    FOR old_check IN
        SELECT conname FROM pg_constraint
        WHERE conrelid = 'societies'::regclass AND contype = 'c'
            AND conkey = ARRAY[(SELECT attnum FROM pg_attribute
                WHERE attrelid = 'societies'::regclass AND attname = 'status')]::smallint[]
    LOOP
        EXECUTE format('ALTER TABLE societies DROP CONSTRAINT %I', old_check.conname);
    END LOOP;
END $$;
ALTER TABLE societies ADD CONSTRAINT ck_society_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED'));

-- Remove every obsolete all-status uniqueness rule on this exact pair, regardless of its old name.
DO $$
DECLARE old_unique RECORD;
DECLARE pair SMALLINT[];
BEGIN
    SELECT array_agg(attnum ORDER BY attnum) INTO pair FROM pg_attribute
        WHERE attrelid = 'membership_applications'::regclass AND attname IN ('applicant_id', 'society_id');
    FOR old_unique IN
        SELECT conname FROM pg_constraint WHERE conrelid = 'membership_applications'::regclass
            AND contype = 'u' AND (SELECT array_agg(n ORDER BY n) FROM unnest(conkey) n) = pair
    LOOP
        EXECUTE format('ALTER TABLE membership_applications DROP CONSTRAINT %I', old_unique.conname);
    END LOOP;
    FOR old_unique IN
        SELECT c.relname FROM pg_index i JOIN pg_class c ON c.oid = i.indexrelid
        WHERE i.indrelid = 'membership_applications'::regclass AND i.indisunique AND NOT i.indisprimary
            AND i.indpred IS NULL AND i.indexprs IS NULL AND i.indnkeyatts = 2
            AND (SELECT array_agg(n ORDER BY n) FROM unnest(i.indkey::smallint[]) n) = pair
    LOOP
        EXECUTE format('DROP INDEX %I', old_unique.relname);
    END LOOP;
END $$;
DROP INDEX IF EXISTS uk_application_pending;
CREATE UNIQUE INDEX uk_application_pending ON membership_applications (applicant_id, society_id) WHERE status = 'PENDING';

CREATE TABLE IF NOT EXISTS membership_issuance_jobs (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL REFERENCES membership_applications(id),
    membership_id UUID NOT NULL REFERENCES memberships(id),
    status VARCHAR(32) NOT NULL CHECK (status IN ('WAITING_FOR_HOLDER')),
    queued_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    valid_from TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    valid_until TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_issuance_job_application UNIQUE (application_id),
    CONSTRAINT ck_issuance_job_dates CHECK (valid_until > valid_from AND queued_at >= valid_from AND queued_at < valid_until)
);
CREATE INDEX IF NOT EXISTS idx_issuance_job_waiting ON membership_issuance_jobs (status, queued_at);
