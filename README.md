# UNSWSoc

Spring Boot 4.1.1, Java 21, Gradle 9.7.1, PostgreSQL 18, Spring Data JPA, Spring Security, and springdoc-openapi 3.1.1. This proof of concept uses fictional users and verification outcomes. The frontend is a Next.js app with TypeScript, Tailwind CSS and Vitest; see frontend/README.md. Application controllers are not implemented yet.

## Prerequisites

Clone the repository and open a terminal in the project root. On Windows, use Windows PowerShell. On macOS, install [PowerShell 7](https://learn.microsoft.com/en-us/powershell/scripting/install/install-powershell-on-macos) for your processor (Apple Silicon or Intel); its terminal command is `pwsh`. Both platforms use the same scripts.

For Docker commands, start Docker Desktop with Linux containers and Docker Compose. Internet access is required for the first image/dependency download. Java and PostgreSQL run inside Docker.

For local commands, install a Java 21 JDK and start an installed PostgreSQL 18 server. Set `JAVA_HOME` if Java 21 is not the default JDK. On macOS, the script also checks `/usr/libexec/java_home` and the standard Homebrew PostgreSQL 18 locations. The [Homebrew PostgreSQL 18 package](https://formulae.brew.sh/formula/postgresql@18) provides both the server and `psql`.

To run the frontend directly, install Node.js 24; see frontend/README.md. `sh scripts/dev.sh` (or `scripts/dev.ps1` on Windows) also starts it in Docker at http://localhost:5173.

The commands below automatically create `.env` from `.env.example` if needed. An existing `.env` is preserved. Use plain, unquoted `KEY=value` entries. Edit its database credentials and published ports before running if you want different development values. Secret files remain excluded from Git.

For local execution, set `LOCAL_DB_HOST`, `LOCAL_DB_PORT`, `LOCAL_DB_USER`, and `LOCAL_DB_PASSWORD` to match your installed server. The database role must have permission to create databases. Keep `LOCAL_MOCK_DB=unswsoc_local_mock`; remote hosts and other mock database names are rejected. Docker and local credentials are independent.

## One-command workflows

### Windows

| Purpose | Command |
| --- | --- |
| Docker: reset mock DB, seed, and start backend | `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\backend.ps1 mock-docker` |
| Local: reset mock DB, seed, and start backend | `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\backend.ps1 mock-local` |
| Docker: run backend checks before push | `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\backend.ps1 test-docker` |
| Local: run backend checks before push | `powershell -NoProfile -ExecutionPolicy Bypass -File .\scripts\backend.ps1 test-local` |

### macOS

Run these commands from Terminal (zsh or bash); `pwsh` starts PowerShell for the script.

| Purpose | Command |
| --- | --- |
| Docker: reset mock DB, seed, and start backend | `pwsh -NoProfile -File ./scripts/backend.ps1 mock-docker` |
| Local: reset mock DB, seed, and start backend | `pwsh -NoProfile -File ./scripts/backend.ps1 mock-local` |
| Docker: run backend checks before push | `pwsh -NoProfile -File ./scripts/backend.ps1 test-docker` |
| Local: run backend checks before push | `pwsh -NoProfile -File ./scripts/backend.ps1 test-local` |

Validation: all four Windows workflows pass. Unix script behavior has been checked with Linux PowerShell 7; macOS end-to-end execution still needs verification on a Mac.

## Start Backend with Mock Data

`mock-docker` resets this checkout's managed PostgreSQL development volume, recreates PostgreSQL, builds and starts the backend, creates the schema with JPA `ddl-auto: update`, and runs the Mock Data Seeder. The command waits for committed mock records and a responding backend before printing the ready message. Containers continue running in the background afterward.

This command replaces development database data with the same mock personas and relationships. It verifies workspace ownership before deleting the database volume and preserves dependency caches, frontend volumes, and other projects' data. A volume whose ownership cannot be established is refused. Normal application startup does not reset data.

`mock-local` produces the same fixtures using the installed PostgreSQL server. It resets only `unswsoc_local_mock` after checking its workspace ownership marker and database owner. An existing database without the matching marker is refused. The backend continues in the background; repeating the command replaces only this workspace's managed backend process. Logs are written to `.local-tools/backend-local/`.

| Service | Docker default | Local default |
| --- | --- | --- |
| Backend | http://localhost:8080 | http://localhost:8081 |
| Swagger UI | http://localhost:8080/swagger-ui/index.html | http://localhost:8081/swagger-ui/index.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs | http://localhost:8081/v3/api-docs |
| PostgreSQL | `localhost:5433` | `localhost:5432` |
| Frontend | http://localhost:5173 | http://localhost:3000 |

The backend connects to `db:5432` inside Compose. Published ports bind to localhost and can be changed in `.env`. Use Docker Desktop to view container logs or stop the development services.

## Run Backend Tests Before Push

`test-docker` builds the current source and runs a clean Gradle build, Checkstyle, and all backend JUnit tests against fresh PostgreSQL 18 in a separate temporary Compose project. No manual test database creation or seed command is needed.

Test results appear in the console. Any failed check or test makes the command exit with a nonzero status. Its temporary containers, network, and database volume are cleaned up after success or failure. The running mock backend and its database remain untouched.

`test-local` runs the same checks without Docker against a newly created `unswsoc_test_<random>` database on the installed PostgreSQL server. Its temporary database is dropped after success or failure. Neither test command depends on the demo data.

The tests cover PostgreSQL connectivity, mock data and relationships, idempotency, existing-state preservation, scoped roles, event registration and attendance, voting and option ownership, database constraints, credential storage rules, seed activation guards, Swagger UI, automatic controller discovery, and protected application routes.

## Mock data

| Persona | Fictional email | zID (test-mode sign-in) | Roles | Active membership | Application |
| --- | --- | --- | --- | --- | --- |
| Alice | `alice.student@example.test` | `z0000001` | Global STUDENT | Chess | Coding: PENDING |
| Bob | `bob.student@example.test` | `z0000002` | Global STUDENT | Coding | Chess: REJECTED |
| Emma | `emma.executive@example.test` | `z0000003` | STUDENT; Chess EXECUTIVE | Chess | None |
| Alex | `alex.admin@example.test` | `z0000004` | Global ADMIN | None | None |
| Sam | `sam.student@example.test` | `z0000005` | Global STUDENT | None | Chess: PENDING |
| Priya | `priya.student@example.test` | `z0000006` | Global STUDENT | None | Chess: PENDING |

Chess and Coding are APPROVED; Robotics is PENDING. Emma has no Coding executive assignment. Alice and Bob each have a separate mock STUDENT_ELIGIBILITY / VALID application verification result.

A fresh environment contains the following records. Business dates and relationships are fixed; UUIDs and creation timestamps are generated after each reset. In test mode (`VC_MODE=simulated`, the default) you can sign in as a persona by entering its zID in the simulated wallet, e.g. `z0000003` to review Chess applications as Emma.

| Table | Seeded rows |
| --- | --- |
| `users` | 6 |
| `societies` | 3 |
| `memberships` | 3 |
| `roles` | 3 |
| `role_assignments` | 7 |
| `membership_applications` | 4 |
| `credential_verification_results` | 7 |
| `events` | 2 |
| `event_registrations` | 3 |
| `attendance_records` | 2 |
| `votes` | 2 |
| `vote_options` | 4 |
| `vote_ballots` | 3 |

| Activity | Society | Status | Mock participants |
| --- | --- | --- | --- |
| Chess Social (`chess-social`) | Chess | COMPLETED | Alice and Emma registered and checked in |
| Coding Workshop (`coding-workshop`) | Coding | PUBLISHED | Bob registered |
| Chess Activity Vote (`chess-activity`) | Chess | CLOSED | Alice and Emma each cast one ballot |
| Coding Workshop Vote (`coding-workshop-topic`) | Coding | OPEN | Bob cast one ballot |

Each vote has two options. Attendance records reference two EVENT_CHECK_IN / VALID results; ballots reference three VOTING_ELIGIBILITY / VALID results. These five activity results have no application link and contain no raw credential data.

Repeating the seeder fills missing fixtures using stable slugs and relationship keys. Existing user, membership, registration, event, and vote states remain authoritative. New activity records require an active user, approved society, and membership valid at the fixed fixture time. Cancelled registrations do not gain attendance records.

## Data model and API documentation

The backend contains 13 JPA entities with Spring Data repositories: users, societies, memberships, roles, role assignments, membership applications, verification results, events, event registrations, attendance records, votes, vote options, and ballots. Unique keys and foreign keys protect their relationships. Membership and application records represent the current state of each user/society pair.

STUDENT and ADMIN are global roles. EXECUTIVE always refers to a specific society. Application workflow data and verification outcomes are stored in separate tables; raw credentials, presentations, tokens, private keys, and provider payloads are never persisted by this model.

Each user has at most one registration and attendance record per event and one ballot per vote. A composite foreign key prevents a ballot from selecting another vote's option. Optional attendance and ballot verification links validate the same user, the matching purpose, and a VALID outcome. These are persistence models and mock fixtures; event and voting REST APIs remain separate implementation tasks.

[springdoc-openapi](https://springdoc.org/) automatically discovers Spring MVC controllers and generates their API documentation. Swagger UI and OpenAPI JSON are available without authentication in the development profile; other application routes retain authentication. There are currently no application controllers, so the API operation list is empty until controllers are added. A test-only controller verifies automatic discovery without adding a demo endpoint.

Mock seeding requires the development profile and an explicit enabled flag. The mock command supplies both. Production profiles block seeding, validate the existing schema, and disable API documentation. No Flyway, Liquibase, or H2 dependency is used.

## ERD

```mermaid
erDiagram
    users {
        uuid id PK
        timestamptz created_at
        varchar(100) display_name
        varchar(254) email UK
        varchar(20) status
        timestamptz updated_at
    }
    societies {
        uuid id PK
        timestamptz created_at
        varchar(2000) description
        varchar(150) name
        varchar(100) slug UK
        varchar(20) status
        timestamptz updated_at
    }
    memberships {
        uuid id PK
        timestamptz expires_at "nullable"
        timestamptz joined_at
        varchar(20) status
        uuid society_id FK
        uuid user_id FK
    }
    roles {
        varchar(20) name PK
    }
    role_assignments {
        uuid id PK
        varchar(20) role_name FK
        uuid society_id FK "nullable"
        uuid user_id FK
    }
    membership_applications {
        uuid id PK
        timestamptz applied_at
        timestamptz reviewed_at "nullable"
        varchar(20) status
        uuid applicant_id FK
        uuid reviewed_by_id FK "nullable"
        uuid society_id FK
    }
    credential_verification_results {
        uuid id PK
        varchar(30) verification_purpose
        varchar(20) verification_status
        timestamptz verified_at
        uuid application_id FK "nullable"
        uuid user_id FK
    }
    events {
        uuid id PK
        varchar(2000) description
        timestamptz ends_at
        varchar(200) location
        varchar(100) slug UK
        timestamptz starts_at
        varchar(20) status
        varchar(150) title
        uuid society_id FK
    }
    event_registrations {
        uuid id PK
        timestamptz registered_at
        varchar(20) status
        uuid event_id FK
        uuid user_id FK
    }
    attendance_records {
        uuid id PK
        timestamptz checked_in_at
        uuid event_id FK
        uuid user_id FK
        uuid verification_result_id FK "nullable"
    }
    votes {
        uuid id PK
        timestamptz closes_at
        varchar(2000) description
        timestamptz opens_at
        varchar(100) slug UK
        varchar(20) status
        varchar(150) title
        uuid society_id FK
    }
    vote_options {
        uuid id PK
        varchar(150) label
        integer position
        uuid vote_id FK
    }
    vote_ballots {
        uuid id PK
        timestamptz cast_at
        uuid option_id FK
        uuid vote_id FK
        uuid user_id FK
        uuid verification_result_id FK "nullable"
    }
    societies ||..o{ memberships : society_id
    users ||..o{ memberships : user_id
    roles ||..o{ role_assignments : role_name
    societies o|..o{ role_assignments : society_id
    users ||..o{ role_assignments : user_id
    users ||..o{ membership_applications : applicant_id
    users o|..o{ membership_applications : reviewed_by_id
    societies ||..o{ membership_applications : society_id
    membership_applications o|..o{ credential_verification_results : application_id
    users ||..o{ credential_verification_results : user_id
    societies ||..o{ events : society_id
    events ||..o{ event_registrations : event_id
    users ||..o{ event_registrations : user_id
    events ||..o{ attendance_records : event_id
    users ||..o{ attendance_records : user_id
    credential_verification_results o|..o{ attendance_records : verification_result_id
    societies ||..o{ votes : society_id
    votes ||..o{ vote_options : vote_id
    vote_options ||..o{ vote_ballots : option_id
    votes ||..o{ vote_ballots : vote_id
    users ||..o{ vote_ballots : user_id
    credential_verification_results o|..o{ vote_ballots : verification_result_id
```

## Real CredWorks sign-in

Set `VC_MODE=credworks`, `VC_MANAGEMENT_URL` and `VC_MANAGEMENT_TOKEN` only after
registering the runtime. Also set `VC_INSTITUTION_ID`, `VC_ISSUER_DID`,
`VC_VERIFIER_DID`, `VC_ISSUER_KEY_THUMBPRINT` and `VC_VERIFIER_KEY_THUMBPRINT` from
the accepted issuer and registered verifier configuration. Key thumbprints are
43-character base64url SHA-256 JWK thumbprints. Missing trust settings prevent
real mode from starting; simulated mode does not require them.

The portal checks the exact Education credential type, definition and version,
request profile, disclosure paths, key pins and evidence delivery deadline before
returning verified claims. Evidence stays in memory and is never persisted or
logged. The account namespace belongs to this one pinned issuer and institution.
Do not switch to another issuer or institution against an existing account database
without an account migration. Supporting multiple issuers requires issuer-scoped
account keys first.

Before enabling real sign-in, complete a live wallet test on the agreed Android
release: approve sign-in and confirm account continuity; decline a request; test
expiry, replay and runtime unavailability; then return from the wallet near the
displayed deadline. Unit tests use mocked runtime responses and do not establish
physical wallet compatibility. Keep management tokens, capabilities, credential
payloads and student IDs out of test logs and screenshots.

Real sign-in starts reuse the browser's active request. Expired requests can be
replaced, but the runtime exposes no cancellation endpoint, so abandoned and
ambiguous starts continue to count against admission capacity through expiry and
a retention interval. Real mode defaults to 32 outstanding allocations, 12 new
starts per rolling minute and a five-second browser cooldown. Configure
`unswsoc.auth.sign-in.max-outstanding`, `starts-per-minute`, `browser-cooldown`
and `retention` in the backend configuration after confirming runtime limits with
the client. The retention default is ten minutes. Admission and runtime failures
return retryable HTTP 429 or 503 responses with `Retry-After`, without invalidating
an existing authenticated session. The limits are local to one backend process;
multiple replicas require shared admission state or equivalent gateway limits.

## PostgreSQL schema

| Table | Column | SQL type | Nullable | Key / reference |
| --- | --- | --- | --- | --- |
| `users` | `id` | `uuid` | No | PK |
| `users` | `created_at` | `timestamp(6) with time zone` | No |  |
| `users` | `display_name` | `varchar(100)` | No |  |
| `users` | `email` | `varchar(254)` | No | UNIQUE |
| `users` | `status` | `varchar(20)` | No |  |
| `users` | `updated_at` | `timestamp(6) with time zone` | No |  |
| `societies` | `id` | `uuid` | No | PK |
| `societies` | `created_at` | `timestamp(6) with time zone` | No |  |
| `societies` | `description` | `varchar(2000)` | No |  |
| `societies` | `name` | `varchar(150)` | No |  |
| `societies` | `slug` | `varchar(100)` | No | UNIQUE |
| `societies` | `status` | `varchar(20)` | No |  |
| `societies` | `updated_at` | `timestamp(6) with time zone` | No |  |
| `memberships` | `id` | `uuid` | No | PK |
| `memberships` | `expires_at` | `timestamp(6) with time zone` | Yes |  |
| `memberships` | `joined_at` | `timestamp(6) with time zone` | No |  |
| `memberships` | `status` | `varchar(20)` | No |  |
| `memberships` | `society_id` | `uuid` | No | FK -> `societies.id` |
| `memberships` | `user_id` | `uuid` | No | FK -> `users.id` |
| `roles` | `name` | `varchar(20)` | No | PK |
| `role_assignments` | `id` | `uuid` | No | PK |
| `role_assignments` | `role_name` | `varchar(20)` | No | FK -> `roles.name` |
| `role_assignments` | `society_id` | `uuid` | Yes | FK -> `societies.id` |
| `role_assignments` | `user_id` | `uuid` | No | FK -> `users.id` |
| `membership_applications` | `id` | `uuid` | No | PK |
| `membership_applications` | `applied_at` | `timestamp(6) with time zone` | No |  |
| `membership_applications` | `reviewed_at` | `timestamp(6) with time zone` | Yes |  |
| `membership_applications` | `status` | `varchar(20)` | No |  |
| `membership_applications` | `applicant_id` | `uuid` | No | FK -> `users.id` |
| `membership_applications` | `reviewed_by_id` | `uuid` | Yes | FK -> `users.id` |
| `membership_applications` | `society_id` | `uuid` | No | FK -> `societies.id` |
| `credential_verification_results` | `id` | `uuid` | No | PK |
| `credential_verification_results` | `verification_purpose` | `varchar(30)` | No |  |
| `credential_verification_results` | `verification_status` | `varchar(20)` | No |  |
| `credential_verification_results` | `verified_at` | `timestamp(6) with time zone` | No |  |
| `credential_verification_results` | `application_id` | `uuid` | Yes | FK -> `membership_applications.id` |
| `credential_verification_results` | `user_id` | `uuid` | No | FK -> `users.id` |
| `events` | `id` | `uuid` | No | PK |
| `events` | `description` | `varchar(2000)` | No |  |
| `events` | `ends_at` | `timestamp(6) with time zone` | No |  |
| `events` | `location` | `varchar(200)` | No |  |
| `events` | `slug` | `varchar(100)` | No | UNIQUE |
| `events` | `starts_at` | `timestamp(6) with time zone` | No |  |
| `events` | `status` | `varchar(20)` | No |  |
| `events` | `title` | `varchar(150)` | No |  |
| `events` | `society_id` | `uuid` | No | FK -> `societies.id` |
| `event_registrations` | `id` | `uuid` | No | PK |
| `event_registrations` | `registered_at` | `timestamp(6) with time zone` | No |  |
| `event_registrations` | `status` | `varchar(20)` | No |  |
| `event_registrations` | `event_id` | `uuid` | No | FK -> `events.id` |
| `event_registrations` | `user_id` | `uuid` | No | FK -> `users.id` |
| `attendance_records` | `id` | `uuid` | No | PK |
| `attendance_records` | `checked_in_at` | `timestamp(6) with time zone` | No |  |
| `attendance_records` | `event_id` | `uuid` | No | FK -> `events.id` |
| `attendance_records` | `user_id` | `uuid` | No | FK -> `users.id` |
| `attendance_records` | `verification_result_id` | `uuid` | Yes | FK -> `credential_verification_results.id` |
| `votes` | `id` | `uuid` | No | PK |
| `votes` | `closes_at` | `timestamp(6) with time zone` | No |  |
| `votes` | `description` | `varchar(2000)` | No |  |
| `votes` | `opens_at` | `timestamp(6) with time zone` | No |  |
| `votes` | `slug` | `varchar(100)` | No | UNIQUE |
| `votes` | `status` | `varchar(20)` | No |  |
| `votes` | `title` | `varchar(150)` | No |  |
| `votes` | `society_id` | `uuid` | No | FK -> `societies.id` |
| `vote_options` | `id` | `uuid` | No | PK |
| `vote_options` | `label` | `varchar(150)` | No |  |
| `vote_options` | `position` | `integer` | No |  |
| `vote_options` | `vote_id` | `uuid` | No | FK -> `votes.id` |
| `vote_ballots` | `id` | `uuid` | No | PK |
| `vote_ballots` | `cast_at` | `timestamp(6) with time zone` | No |  |
| `vote_ballots` | `option_id` | `uuid` | No | Composite FK (`option_id`, `vote_id`) -> `vote_options(id, vote_id)` |
| `vote_ballots` | `vote_id` | `uuid` | No | FK -> `votes.id`; composite FK -> `vote_options.vote_id` |
| `vote_ballots` | `user_id` | `uuid` | No | FK -> `users.id` |
| `vote_ballots` | `verification_result_id` | `uuid` | Yes | FK -> `credential_verification_results.id` |

## Constraints and indexes

| Table | Constraint / index | Definition |
| --- | --- | --- |
| `users` | `uk_user_email` | UNIQUE (`email`) |
| `users` | CHECK | `status IN ('ACTIVE', 'SUSPENDED')` |
| `societies` | `uk_society_slug` | UNIQUE (`slug`) |
| `societies` | CHECK | `status IN ('PENDING', 'APPROVED', 'SUSPENDED')` |
| `memberships` | `uk_membership_user_society` | UNIQUE (`user_id`, `society_id`) |
| `memberships` | CHECK | `status IN ('ACTIVE', 'EXPIRED', 'REVOKED')` |
| `memberships` | CHECK | `expires_at IS NULL OR expires_at > joined_at` |
| `roles` | CHECK | `name IN ('STUDENT', 'EXECUTIVE', 'ADMIN')` |
| `role_assignments` | `uk_role_assignment_scope` | UNIQUE INDEX (`user_id`, `role_name`, (`society_id`)) NULLS NOT DISTINCT |
| `role_assignments` | CHECK | `(role_name = 'EXECUTIVE' AND society_id IS NOT NULL) OR (role_name IN ('STUDENT', 'ADMIN') AND society_id IS NULL)` |
| `membership_applications` | `uk_application_applicant_society` | UNIQUE (`applicant_id`, `society_id`) |
| `membership_applications` | CHECK | `status IN ('PENDING', 'APPROVED', 'REJECTED')` |
| `membership_applications` | CHECK | `(status = 'PENDING' AND reviewed_at IS NULL AND reviewed_by_id IS NULL) OR (status IN ('APPROVED', 'REJECTED') AND reviewed_at IS NOT NULL AND reviewed_by_id IS NOT NULL AND reviewed_at >= applied_at)` |
| `credential_verification_results` | CHECK | `verification_purpose IN ('STUDENT_ELIGIBILITY', 'MEMBERSHIP_ELIGIBILITY', 'EVENT_CHECK_IN', 'VOTING_ELIGIBILITY')` |
| `credential_verification_results` | CHECK | `verification_status IN ('VALID', 'INVALID', 'EXPIRED', 'REVOKED', 'ERROR')` |
| `events` | `uk_event_slug` | UNIQUE (`slug`) |
| `events` | CHECK | `status IN ('DRAFT', 'PUBLISHED', 'COMPLETED', 'CANCELLED')` |
| `events` | CHECK | `ends_at > starts_at` |
| `event_registrations` | `uk_event_registration_event_user` | UNIQUE (`event_id`, `user_id`) |
| `event_registrations` | CHECK | `status IN ('REGISTERED', 'CANCELLED')` |
| `attendance_records` | `uk_attendance_event_user` | UNIQUE (`event_id`, `user_id`) |
| `votes` | `uk_vote_slug` | UNIQUE (`slug`) |
| `votes` | CHECK | `status IN ('DRAFT', 'OPEN', 'CLOSED', 'CANCELLED')` |
| `votes` | CHECK | `closes_at > opens_at` |
| `vote_options` | `uk_vote_option_position` | UNIQUE (`vote_id`, `position`) |
| `vote_options` | `uk_vote_option_id_vote` | UNIQUE (`id`, `vote_id`) |
| `vote_options` | CHECK | `position >= 1` |
| `vote_ballots` | `uk_vote_ballot_vote_user` | UNIQUE (`vote_id`, `user_id`) |
| `vote_ballots` | `fk_vote_ballot_option` | FOREIGN KEY (`option_id`, `vote_id`) REFERENCES `vote_options(id, vote_id)` |

## Frontend

The frontend lives in frontend/ and meets the requirements below. See frontend/README.md for how to run it and how API calls reach the backend.

- Provide `dev`, `lint`, `test`, and `build` scripts.
- The `dev` script must accept `--hostname 0.0.0.0 --port 5173`, as the optional Compose service passes those arguments.
- The `test` script must run once and exit with a failure status when a test fails under `CI=true`; configure the test runner's watch settings accordingly.
- Configure the development server to proxy API requests to `API_PROXY_TARGET` (`http://backend:8080` inside Compose). Browser code should use relative API URLs; it cannot resolve Docker service names.

Frontend checks can run locally with:

```sh
cd frontend
npm ci
npm run lint
npm test
npm run build
```

## Membership credential issuance contract (H18CBANANA-12)

`MembershipCredentialIssuer` is the backend boundary for starting a membership
credential offer and reading its issuance status. It complements `VcPlatformClient`,
which verifies presentations. This first slice defines the contract and simulator;
approval now creates the local membership and a durable issuance preparation job.
No real issuance request or public wallet endpoint is introduced here.

Build `MembershipIssuanceRequest` from an authorized approved membership, its
society, an operator-approved credential configuration and an independently
authorized wallet key thumbprint. It contains membership and society IDs, validity
dates and an offer deadline, without a zID, name or email. Use Unix-second precision.
The configured CredWorks subject definition must be agreed before the real adapter
maps these domain fields into `claims`; this does not register a membership schema.
CredWorks offer creation also requires an exact configuration ID, recipient JWK
thumbprint, credential validity and an offer deadline no more than ten minutes away.

Generate an operation ID on the server once per deliberate issuance attempt and
reuse the identical request on retries. The simulator returns the same offer for
concurrent or later duplicates and rejects changed input under the same ID. Failed
or expired operations are not silently replaced. Polling is repeatable and returns
`PENDING`, `ISSUED`, `FAILED` or `EXPIRED`. An offer is not a credential, and `ISSUED`
records issuance, not proof of wallet storage or current membership eligibility.

In simulated mode, `completeIssuance(id, true/false)` supplies the wallet outcome;
`setAvailable(false)` simulates an outage. Every offer and result is marked
simulated, and the handoff uses `unswsoc-simulated-issuance:`. Nothing contacts a
real wallet. Request and handoff string representations are redacted. The simulator
keeps at most 1,000 operations in memory, including retry history, and refuses new
operations at capacity rather than losing duplicate protection. Restarting resets
test state. This is not durable production idempotency.

Real mode uses `UnavailableMembershipCredentialIssuer` until the real adapter is
implemented. It always throws rather than issuing simulated success. The next slice
must authorize and bind the holder, persist issuance attempts and correlations,
map the approved membership definition, and reconcile uncertain remote outcomes.
The runtime offer endpoint does not document an idempotency key, so local retry
behaviour alone cannot guarantee duplicate-free real issuance. Keep approval and
issuance status separate: an issuer outage must not undo an approved membership.

### Approval-to-issuance preparation

Approval writes one `membership_issuance_jobs` row in the same database transaction
as the membership. The approved application has a unique job, whose server-generated
ID is the future issuance operation ID. Concurrent decisions are serialized by the
existing application row lock. Rejection and unauthorized decisions create no job;
rollback removes both approval and its intent. Renewal creates a new job for its new
application and preserves previous jobs' validity snapshots.

When an admin approves a new society, its founder membership also gets a job in
the same transaction as society approval and the president role. This job records
`society_approval_id` instead of creating a membership application. Every job has
exactly one approval source. Each application and each founding society approval
can have only one job, including under concurrent approvals. The society must
still be approved by an admin and its requester must match the membership holder.
Changing presidents later does not create another founder job.

Existing databases need `V4__founder_membership_issuance.sql` through the Flyway
rollout before this code is deployed. It preserves application jobs while adding
the founder source and its constraints. This integration follows !48 and the
Flyway changes in !44. Until !44 is integrated, this branch is for development
and cannot be deployed to an existing database: current dev does not run these
migrations, and Hibernate update will not remove the old application NOT NULL
constraint. Reconcile the migration version with the student-ID and voting
migrations before merge; do not let Hibernate update an existing schema.

The job starts at `WAITING_FOR_HOLDER`, not `PENDING` or `ISSUED`. Approval does not
call the wallet service, require an Android device, or invent a recipient key. A
wallet outage therefore cannot undo approval. The table contains relational IDs,
state and dates only, not wallet links, credentials, zIDs or holder keys. Fresh
development databases can use Hibernate schema creation. Existing databases must
use Flyway for this change. The older `backend/db/membership-issuance-jobs.sql`
creates only the application-based schema and does not upgrade founder issuance.
Existing approvals are not automatically backfilled.

There is deliberately no dispatcher or public queue/status endpoint yet. Before
dispatching, the next slice must independently authorize the holder and configured
schema, recheck that the membership is still active and matches this exact term,
persist the immutable outgoing request, and track ambiguous remote outcomes. Old
queued terms must never issue a credential for a renewed or revoked membership.
The real adapter, authorized wallet handoff and recovery worker require further
commits. This story is not complete until real issuance is wired and verified.

### Rechecking a queued job's membership eligibility

`MembershipIssuanceEligibilityService.check(jobId)` is an internal, read-only
pre-dispatch check. It compares the job's approved validity snapshot with the
current membership and returns `ELIGIBLE` or a specific refusal reason. Only a
waiting job with a valid application or founding society approval, the matching student and society, an
active membership and an exactly matching term can be eligible. Its term must
have started and must not have reached its expiry. Suspended accounts and
societies that are no longer approved are refused too.

The repository reads scalar values in one database statement rather than trusting
a previously loaded JPA entity. Repeated checks therefore observe changes visible
to the current transaction even when managed entities are stale. The clock is
sampled after the query, and timestamp comparisons retain stored precision. A
missing job is ineligible; a database failure propagates and must never be treated
as permission to issue. Checking does not update the job, membership or approval.

This result is a point-in-time membership check, not holder authorization, a job
claim, an issuance result or a reservation. It must not be cached as permission
for later dispatch. A future dispatcher must use it at dispatch time and coordinate
concurrent renewal/revocation with its claim and send workflow. There is still no
dispatcher or public eligibility/status endpoint, and no real issuer call is made.
The eligibility check itself does not change stored state.

## Git workflow

`dev` is the integration branch. Create feature and fix branches from the latest
`origin/dev`, include the Jira key in their names and commits, and target their MRs
at `dev`. Every merge needs peer review and passing CI.

`main` is reserved for demo releases through a reviewed MR from `dev` to `main`.
If changes have landed only on `main`, restore them to `dev` through an integration
MR without rewriting history. Do not push directly to either shared branch.

The `merge-request-target` CI job rejects feature and fix MRs targeting `main`.
A Maintainer must enable **Pipelines must succeed** for this to block merges.

## GitLab CI

Existing merge request, default-branch, and dev-branch pipelines run backend checks against a fresh CI database. To block failed pipelines from merging, a Maintainer must enable **Settings > Merge requests > Merge checks > Pipelines must succeed** and leave skipped pipelines excluded from success. A compatible Linux container runner is required.

The frontend job runs only when `frontend/package.json` exists. It runs `npm ci`, lint, tests with `CI=true`, and build.
