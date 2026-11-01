-- Historical reference only. Flyway V1/V2 now owns this table; do not apply this file manually.
CREATE TABLE membership_issuance_jobs (
    id UUID PRIMARY KEY,
    application_id UUID NOT NULL REFERENCES membership_applications(id),
    membership_id UUID NOT NULL REFERENCES memberships(id),
    status VARCHAR(32) NOT NULL CHECK (status IN ('WAITING_FOR_HOLDER')),
    queued_at TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_from TIMESTAMP WITH TIME ZONE NOT NULL,
    valid_until TIMESTAMP WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_issuance_job_application UNIQUE (application_id),
    CONSTRAINT ck_issuance_job_dates CHECK (valid_until > valid_from AND queued_at >= valid_from AND queued_at < valid_until)
);
CREATE INDEX idx_issuance_job_waiting ON membership_issuance_jobs (status, queued_at);
