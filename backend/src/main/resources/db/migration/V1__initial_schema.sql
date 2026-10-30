-- Application records contain references and verification outcomes, never raw credentials.
CREATE TABLE users (
    id UUID PRIMARY KEY,
    display_name VARCHAR(100) NOT NULL,
    email VARCHAR(254) NOT NULL,
    student_id VARCHAR(20),
    status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'SUSPENDED')),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_user_email UNIQUE (email),
    CONSTRAINT uk_user_student_id UNIQUE (student_id)
);

CREATE TABLE societies (
    id UUID PRIMARY KEY,
    slug VARCHAR(100) NOT NULL,
    name VARCHAR(150) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    category VARCHAR(20) CHECK (category IN ('FACULTY', 'CULTURAL', 'FAITH', 'SPECIAL_INTEREST', 'SOCIAL_JUSTICE', 'SPORT')),
    status VARCHAR(20) NOT NULL,
    requested_by_id UUID REFERENCES users(id),
    reviewed_by_id UUID REFERENCES users(id),
    rejection_reason VARCHAR(500),
    created_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    updated_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_society_slug UNIQUE (slug),
    CONSTRAINT ck_society_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED'))
);
CREATE INDEX idx_society_status_name ON societies (status, name);

CREATE TABLE roles (
    name VARCHAR(20) PRIMARY KEY CHECK (name IN ('STUDENT', 'EXECUTIVE', 'ADMIN'))
);

CREATE TABLE role_assignments (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    role_name VARCHAR(20) NOT NULL REFERENCES roles(name),
    society_id UUID REFERENCES societies(id),
    title VARCHAR(50),
    CONSTRAINT ck_role_assignment_scope CHECK (
        (role_name = 'EXECUTIVE' AND society_id IS NOT NULL)
        OR (role_name IN ('STUDENT', 'ADMIN') AND society_id IS NULL)
    )
);
CREATE UNIQUE INDEX uk_role_assignment_scope ON role_assignments (user_id, role_name, society_id) NULLS NOT DISTINCT;

CREATE TABLE memberships (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    society_id UUID NOT NULL REFERENCES societies(id),
    status VARCHAR(20) NOT NULL CHECK (status IN ('ACTIVE', 'EXPIRED', 'REVOKED')),
    joined_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    expires_at TIMESTAMP(6) WITH TIME ZONE,
    CONSTRAINT uk_membership_user_society UNIQUE (user_id, society_id),
    CONSTRAINT ck_membership_dates CHECK (expires_at IS NULL OR expires_at > joined_at)
);

CREATE TABLE membership_applications (
    id UUID PRIMARY KEY,
    applicant_id UUID NOT NULL REFERENCES users(id),
    society_id UUID NOT NULL REFERENCES societies(id),
    status VARCHAR(20) NOT NULL CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED')),
    applied_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    reviewed_at TIMESTAMP(6) WITH TIME ZONE,
    reviewed_by_id UUID REFERENCES users(id),
    CONSTRAINT ck_application_review CHECK (
        (status = 'PENDING' AND reviewed_at IS NULL AND reviewed_by_id IS NULL)
        OR (status IN ('APPROVED', 'REJECTED') AND reviewed_at IS NOT NULL
            AND reviewed_by_id IS NOT NULL AND reviewed_at >= applied_at)
    )
);
CREATE UNIQUE INDEX uk_application_pending ON membership_applications (applicant_id, society_id) WHERE status = 'PENDING';

CREATE TABLE credential_verification_results (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    application_id UUID REFERENCES membership_applications(id),
    verification_purpose VARCHAR(30) NOT NULL CHECK (verification_purpose IN (
        'STUDENT_ELIGIBILITY', 'MEMBERSHIP_ELIGIBILITY', 'EVENT_CHECK_IN', 'VOTING_ELIGIBILITY')),
    verification_status VARCHAR(20) NOT NULL CHECK (verification_status IN ('VALID', 'INVALID', 'EXPIRED', 'REVOKED', 'ERROR')),
    verified_at TIMESTAMP(6) WITH TIME ZONE NOT NULL
);

CREATE TABLE events (
    id UUID PRIMARY KEY,
    slug VARCHAR(100) NOT NULL,
    society_id UUID NOT NULL REFERENCES societies(id),
    title VARCHAR(150) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    location VARCHAR(200) NOT NULL,
    starts_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    ends_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('DRAFT', 'PUBLISHED', 'COMPLETED', 'CANCELLED')),
    CONSTRAINT uk_event_slug UNIQUE (slug),
    CONSTRAINT ck_event_dates CHECK (ends_at > starts_at)
);

CREATE TABLE event_registrations (
    id UUID PRIMARY KEY,
    user_id UUID NOT NULL REFERENCES users(id),
    event_id UUID NOT NULL REFERENCES events(id),
    status VARCHAR(20) NOT NULL CHECK (status IN ('REGISTERED', 'CANCELLED')),
    registered_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_event_registration_event_user UNIQUE (event_id, user_id)
);

CREATE TABLE attendance_records (
    id UUID PRIMARY KEY,
    event_id UUID NOT NULL REFERENCES events(id),
    user_id UUID NOT NULL REFERENCES users(id),
    verification_result_id UUID REFERENCES credential_verification_results(id),
    checked_in_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_attendance_event_user UNIQUE (event_id, user_id)
);

CREATE TABLE votes (
    id UUID PRIMARY KEY,
    slug VARCHAR(100) NOT NULL,
    society_id UUID NOT NULL REFERENCES societies(id),
    title VARCHAR(150) NOT NULL,
    description VARCHAR(2000) NOT NULL,
    opens_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    closes_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    status VARCHAR(20) NOT NULL CHECK (status IN ('DRAFT', 'OPEN', 'CLOSED', 'CANCELLED')),
    CONSTRAINT uk_vote_slug UNIQUE (slug),
    CONSTRAINT ck_vote_dates CHECK (closes_at > opens_at)
);

CREATE TABLE vote_options (
    id UUID PRIMARY KEY,
    vote_id UUID NOT NULL REFERENCES votes(id),
    label VARCHAR(150) NOT NULL,
    position INTEGER NOT NULL CHECK (position >= 1),
    CONSTRAINT uk_vote_option_position UNIQUE (vote_id, position),
    CONSTRAINT uk_vote_option_id_vote UNIQUE (id, vote_id)
);

CREATE TABLE vote_ballots (
    id UUID PRIMARY KEY,
    vote_id UUID NOT NULL REFERENCES votes(id),
    option_id UUID NOT NULL,
    user_id UUID NOT NULL REFERENCES users(id),
    verification_result_id UUID REFERENCES credential_verification_results(id),
    cast_at TIMESTAMP(6) WITH TIME ZONE NOT NULL,
    CONSTRAINT uk_vote_ballot_vote_user UNIQUE (vote_id, user_id),
    CONSTRAINT fk_vote_ballot_option FOREIGN KEY (option_id, vote_id) REFERENCES vote_options(id, vote_id)
);

CREATE TABLE membership_issuance_jobs (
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
CREATE INDEX idx_issuance_job_waiting ON membership_issuance_jobs (status, queued_at);
