-- Existing jobs retain their approved application. Founder jobs reference society approval instead.
ALTER TABLE membership_issuance_jobs
    ADD COLUMN society_approval_id uuid REFERENCES societies(id),
    ALTER COLUMN application_id DROP NOT NULL,
    ADD CONSTRAINT uk_issuance_job_society_approval UNIQUE (society_approval_id),
    ADD CONSTRAINT ck_issuance_job_approval_source CHECK (
        (application_id IS NOT NULL AND society_approval_id IS NULL)
        OR (application_id IS NULL AND society_approval_id IS NOT NULL)
    );
