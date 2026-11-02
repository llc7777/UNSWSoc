CREATE TABLE membership_issuance_attempts (
    id uuid PRIMARY KEY,
    job_id uuid NOT NULL REFERENCES membership_issuance_jobs(id),
    attempt_number integer NOT NULL CHECK (attempt_number > 0),
    state varchar(20) NOT NULL CHECK (state IN ('SENDING', 'UNCERTAIN', 'OFFERED', 'ISSUED', 'FAILED', 'EXPIRED')),
    simulated boolean NOT NULL,
    started_at timestamptz NOT NULL,
    offer_expires_at timestamptz NOT NULL,
    configuration_id varchar(255) NOT NULL,
    recipient_thumbprint varchar(43) NOT NULL,
    issuance_id varchar(100),
    wallet_uri varchar(4096),
    credential_id varchar(2048),
    reason_code varchar(64),
    CONSTRAINT uk_issuance_attempt_number UNIQUE (job_id, attempt_number),
    CONSTRAINT ck_issuance_attempt_credential CHECK ((state = 'ISSUED') = (credential_id IS NOT NULL))
);
