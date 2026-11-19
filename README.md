# UNSWSoc

UNSWSoc is a student society portal proof of concept built with Next.js 16, TypeScript,
Spring Boot 4.1.1, Java 21, Gradle, Spring Data JPA, PostgreSQL 18, Redis, Spring Session,
Spring Security, Flyway and springdoc-openapi. It uses fictional demonstration data;
it is not connected to live UNSW student systems.

## Requirements

Open a terminal in the cloned repository. Install Docker Desktop with Linux containers,
or Docker Engine with the Docker Compose plugin. Bash is required: use Git Bash on
Windows, or Bash in macOS/Linux Terminal. WSL also works with Docker Desktop's WSL
integration enabled. Start Docker before running a command. Internet access is needed
for the first image and dependency downloads. Host Java, Node.js, PostgreSQL, Redis,
PowerShell and `make` are not required.

## Start with fresh mock data

```bash
bash scripts/docker-mock.sh
```

This command resets only this checkout's **mock** PostgreSQL and Redis volumes,
builds both applications in Docker, applies Flyway migrations, validates the schema,
inserts the mock fixtures, and starts the complete portal. Repeating it deliberately
replaces all mock-mode changes with the same personas and relationships. UUIDs and
creation timestamps are generated anew. The command reports readiness only after
seeding has committed and the frontend can reach the ready backend.

## Start with persistent data

```bash
bash scripts/docker-persistent.sh
```

This command creates an empty application database on first use. Later runs preserve
accounts, societies, applications and Redis data while applying pending migrations.
It **never** enables the mock seeder or deletes database volumes. A first successful
student sign-in creates the student's account and global STUDENT role; no demo admin
or executive is created. Administrator provisioning remains an operator task.

Both commands start frontend, backend, PostgreSQL and Redis containers in the
background. Persistent mode is a local development mode with persistent data, not a
production deployment configuration. The old PowerShell and host-only startup
workflows are retired.

These commands start the portal stack only. For the separate Membership
issuer/verifier, protected configuration, provenance and live acceptance, follow
[Dedicated membership runtime](docs/membership-runtime.md). Neither command launches
or resets an external credential runtime. Mock seeding does not enable a real
issuer/verifier, and resetting fixtures invalidates their old membership IDs.

| Service | Mock | Persistent |
| --- | --- | --- |
| Portal | http://localhost:5173 | http://localhost:5174 |
| Backend | http://localhost:8080 | http://localhost:8082 |
| Swagger UI | http://localhost:8080/swagger-ui/index.html | http://localhost:8082/swagger-ui/index.html |
| OpenAPI JSON | http://localhost:8080/v3/api-docs | http://localhost:8082/v3/api-docs |
| PostgreSQL | `localhost:5433` | `localhost:5434` |
| Redis | Private Docker network | Private Docker network |

The modes have separate ports and can run together. Published ports bind to loopback.
The browser uses same-origin `/api` requests; Next.js forwards them to
`http://backend:8080`. The backend uses `db:5432` and `redis:6379` inside its Compose
network. Backend readiness requires completed startup plus working PostgreSQL and
Redis connections. Frontend readiness checks its actual backend proxy.

## Environment and data safety

The first command creates ignored `.env` from `.env.example` with generated database
and Redis passwords. Existing `.env` values are preserved; a missing Redis password
is added automatically. Never commit `.env`, personal `application-local.yaml` files,
tokens, database dumps or Redis backups. `.env.example` lists all supported Docker
settings with non-secret placeholders.

Set `VC_MODE=simulated` to use the explicitly labelled test wallet, or
`VC_MODE=credworks` with `VC_MANAGEMENT_URL` and private `VC_MANAGEMENT_TOKEN` for the
supplied platform. Missing real-platform configuration fails startup; neither
startup mode silently changes the chosen VC client. Mock data seeding and simulated
VC verification are independent options. External platform credentials and access
must be provided by the operator; this repository does not supply a real wallet or
pretend that simulated verification is live integration.

Change `MOCK_*_PORT` or `PERSISTENT_*_PORT` in `.env` if the defaults are occupied.
`POSTGRES_DB`, `POSTGRES_USER` and `POSTGRES_PASSWORD` configure each isolated
PostgreSQL instance. Changing credentials after a volume is initialized does not
change the existing database password. Redis uses `REDIS_PASSWORD`; `SESSION_TIMEOUT`
defaults to 30 minutes. Only these loopback HTTP workflows disable Secure cookies;
production requires HTTPS and Secure cookies. Session cookies are HttpOnly and
SameSite=Lax, with a different cookie name for each mode. CSRF protection remains enabled.

Compose project names are `unswsoc-mock-<workspace hash>` and
`unswsoc-persistent-<workspace hash>`. Each owns separate `postgres_data` and
`redis_data` named volumes. Before a mock reset, scripts verify the exact project,
workspace and mode labels on containers, volumes and any attached containers. They
remove only those two verified mock volumes. Persistent volumes and old projects'
volumes are not reset. Moving the checkout changes its workspace hash and therefore
selects a new set of volumes; preserve the original volumes when moving data.

Use Docker Desktop to inspect project/container status, view frontend/backend logs,
restart a backend, or stop the four services. Stopping containers preserves volumes.
Do not use global Docker volume pruning or delete persistent volumes to fix a failed
migration. Back up PostgreSQL before schema upgrades, and test restoring the backup
in an isolated database. Redis backups contain session secrets and require restricted
access too. Logs must not contain raw credentials, capabilities, tokens or student IDs.

If startup fails, the script exits unsuccessfully and prints container status and
recent application logs. Resolve the reported migration, VC configuration, network,
port or Docker problem before rerunning. A failed start is never reported as ready.

## Run backend checks before push

```bash
bash scripts/docker-tests.sh
```

The Docker-only verification command runs `clean check build`: compilation,
Checkstyle and all backend JUnit tests. PostgreSQL 18 and Redis are isolated in a
unique temporary Compose project without published ports. Tests do not use mock-mode
fixtures or connect to either running portal database. Results appear in the console;
any failed check or test returns a nonzero exit status. Disposable test resources are
removed after success or failure. Available JUnit XML and HTML reports are copied to
ignored `backend/build/test-results/` and `backend/build/reports/` before cleanup,
including failed runs. Open `backend/build/reports/tests/test/index.html` for details.
Source and Gradle tasks remain available for CI;
no separate host startup workflow is required.

Tests cover the core relational model and seed guards, role scope, application
constraints, fresh/legacy Flyway upgrades, shared credential state, expiration,
concurrent consumption and browser sessions. The shell ownership checks exercise
reset refusal without using a Docker daemon. See the [verification record](docs/verification/H18CBANANA-74.md) and the [integrated failure record](docs/verification/H18CBANANA-77.md)
for executed checks and remaining environment verification. Live EDU_VC integration is not claimed.

## Database migrations

Flyway is the only schema writer. On every application start it migrates the database
before Hibernate runs `ddl-auto: validate`; development, tests and production all
use validation. Hibernate no longer creates or updates tables. `V1__initial_schema.sql`
creates the complete application schema in an empty database. `V2__upgrade_hibernate_schema.sql`
upgrades supported pre-Flyway schemas, including missing nullable additions and the
issuance job table, and replaces legacy all-status application uniqueness with a
PENDING-only unique index. Existing rows and identifiers are retained.
`V3__sprint2_schema.sql` adds ordered society links without changing existing
society descriptions, categories or role assignments.

`V10__opaque_student_identifiers.sql` widens only `users.student_id` to
`varchar(128)` for the published Education sign-in contract. Existing IDs, nulls,
case and unique-index semantics are preserved. V10 is independently merged into
dev through !68 and has been exercised in the isolated acceptance database. Keep
its filename and SQL unchanged. Coordinate future migration versions above the
applied history and recheck the inventory before merging.

Create future schema changes as a new `V<number>__description.sql` under
`backend/src/main/resources/db/migration/`. Never edit an applied version: Flyway
checksums protect history. Test both a fresh database and an upgrade from the
previous version, including data retention and critical constraints. Applied versions
are recorded in `flyway_schema_history`; Hibernate validation alone does not verify
all indexes and constraints.

### Adopting an existing Hibernate database

Normal startup refuses a nonempty database without Flyway history. Global
`baselineOnMigrate` is disabled and Flyway clean is disabled. Legacy adoption is an
explicit operator operation, not part of a mock reset or ordinary persistent start.

1. Back up the original PostgreSQL database and verify a restore into an isolated
   PostgreSQL 18 database. Keep the original volume and backup untouched.
2. For the managed Docker workflow, create the persistent stack normally, stop its
   backend and frontend in Docker Desktop, and restore the full legacy database
   backup into that project's PostgreSQL container. Recreate the target database
   during this deliberate restore so it contains the legacy schema and data rather
   than the new database's Flyway history. Do not restore into mock mode or an
   unrelated running database. Perform and verify this process on a copy first.
3. Set `APP_DB_ADOPT_LEGACY=true` in private `.env` and rerun the same persistent
   startup command. Preflight accepts only the known 13 application tables plus
   optional `membership_issuance_jobs`, expected columns/types, keys and constraints.
   An existing `uk_user_student_id` must be a valid unique index on `users.student_id`;
   incompatible indexes and duplicate nonnull student IDs are refused before baseline.
   Unknown or incompatible schemas fail rather than receiving an automatic baseline.
4. After successful preflight, adoption records baseline version 1 and applies the
   remaining versioned migrations.
   Verify existing account/society/application IDs and counts, migration history,
   rejected-application reapplication, and rejection of duplicate PENDING applications.
5. Return `APP_DB_ADOPT_LEGACY=false`. Keep the tested backup until the upgrade is
   accepted. If preflight refuses the database, investigate its actual schema and add
   a reviewed transition; do not disable validation or delete data to proceed.

For SQL inspection use a database client or the PostgreSQL container terminal in
Docker Desktop. Connect to the selected mode's published port with `.env` credentials.
The following queries inspect migration history, core records and the pending index:

```sql
SELECT version, description, success FROM flyway_schema_history ORDER BY installed_rank;
SELECT display_name, email FROM users ORDER BY display_name;
SELECT name, status FROM societies ORDER BY name;
SELECT applicant_id, society_id, status FROM membership_applications ORDER BY applied_at;
SELECT indexdef FROM pg_indexes WHERE tablename = 'membership_applications';
```

## Shared credential requests and browser sessions

Both the real and simulated presentation clients use Redis-backed request storage.
A request's profile, remote session/capability and deadline are shared across backend
instances; Spring Session Redis also preserves the browser-to-request binding and
signed-in session when a backend restarts. Separate namespaces isolate session data
from VC state and isolate the two modes. Logout invalidates the shared browser session.

Spring Boot binds session settings under `spring.session.data.redis`, including the
configured namespace and immediate flush mode. After upgrading from an older build
that used the default `spring:session` namespace, sign in again; old keys expire normally.
Redis also coordinates presentation allocation and cooldown per browser session.
Concurrent starts across instances reuse one presentation, and polling checks its
shared browser binding instead of a potentially stale HTTP session wrapper.

Lua scripts claim a request atomically before a provider result read:
`PENDING -> PROCESSING -> COMPLETED`. A nonfinal provider result releases the claim
back to PENDING; competing polls receive pending status. A fencing owner token and
bounded processing lease prevent competing consumers from finalizing the same request.
TTL and an explicit deadline check reject expired requests. Sensitive fields expire
at the request deadline and are removed on terminal transitions; short-lived outcome
markers distinguish terminal/replayed requests without retaining capability values.

The current CredWorks ordinary result endpoint retains delivery for retries and
rechecks authority, status and evidence deadlines on every read. A lost response,
HTTP 408/429 or upstream 5xx releases our processing claim for a retry with the exact
same session and private capability, without allocating another presentation.
The browser receives retryable HTTP 503 with `Retry-After`; its binding and pre-auth
session survive, and no account/session callback runs during an outage. The explicit
simulator's SERVICE_OUTAGE outcome uses the same availability response until expiry.

Only result retrieval is retryable. Once validation finishes, our request becomes
terminal before account callbacks begin, so a replay cannot repeat account or session
effects. An expired processing lease or crash remains terminal UNCERTAIN rather than
loosening ownership fencing. Original request and evidence deadlines still apply.
Use a runtime implementing the retained-result contract in
[CredWorks revision 239edc2](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/apps/partner-runtime/src/sessions.ts#L324);
the older read-once runtime cannot provide response-loss recovery. Membership offer
creation remains a separate operation without an idempotency guarantee and is never
automatically retried by this change.

Redis has a dedicated named volume with AOF and `appendfsync everysec`. A backend
restart can reuse surviving Redis state. Redis restart recovery relies on its AOF;
a Redis host/storage failure can lose recent writes (typically up to about one second
with this policy), while a complete volume loss loses sessions and pending requests.
Restoring an older Redis snapshot can also restore stale processing state; the
atomicity guarantee assumes Redis has retained the state transitions. After a
disaster restore, invalidate restored presentation/browser sessions and require fresh
sign-ins rather than replaying potentially consumed capabilities.
TTL is not secure erasure of old AOF files or backups. Restrict Redis/network/storage
access, protect backups and storage encryption, and configure production durability
and high availability separately. Redis is authenticated and has no published host port.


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

A fresh environment contains the following records. Activity dates and relationships are fixed; UUIDs and creation timestamps are generated after each reset. Alice's newly seeded Chess membership expires 14 days after seeding, so she can demonstrate renewal. Repeated seeding preserves its existing expiry and credential state. In test mode (`VC_MODE=simulated`, the default) you can sign in as a persona by entering its zID in the simulated wallet, e.g. `z0000003` to review Chess applications as Emma.

| Table | Seeded rows |
| --- | --- |
| `users` | 6 |
| `societies` | 3 |
| `memberships` | 3 |
| `roles` | 3 |
| `role_assignments` | 7 |
| `membership_applications` | 4 |
| `credential_verification_results` | 7 |
| `events` | 3 |
| `event_registrations` | 3 |
| `attendance_records` | 2 |
| `votes` | 2 |
| `vote_options` | 4 |
| `vote_ballots` | 3 |
| `vote_participations` | 3 |
| `membership_issuance_jobs` | 0; created when a new application is approved |
| `membership_renewals` | 0; created when a member requests renewal |

| Activity | Society | Status | Mock participants |
| --- | --- | --- | --- |
| Chess Social (`chess-social`) | Chess | COMPLETED | Alice and Emma registered and checked in |
| Chess Check-in Demo (`chess-check-in-demo`) | Chess | PUBLISHED | No pre-recorded attendance; open the door check-in page as Emma |
| Coding Workshop (`coding-workshop`) | Coding | PUBLISHED | Bob registered |
| Chess Activity Vote (`chess-activity`) | Chess | CLOSED | Alice and Emma each cast one ballot |
| Coding Workshop Vote (`coding-workshop-topic`) | Coding | OPEN | Bob cast one ballot |

Each vote has two options. Attendance records reference two EVENT_CHECK_IN / VALID results; participation records reference three VOTING_ELIGIBILITY / VALID results. Anonymous ballots contain only the vote and option, with independent IDs and no user, verification or timestamp link. These five activity results have no application link and contain no raw credential data.

The mock check-in demo runs from 1 January 2026 until the end of the 2030 Sydney
membership year. Its extended window is only a development fixture. Real events
are admitted only within their actual published start and end times. Repeating
the seeder preserves the demo event's state and any attendance recorded at its door.

Repeating the seeder fills missing fixtures using stable slugs and relationship keys. Existing user, membership, registration, event, and vote states remain authoritative. New activity records require an active user, approved society, and membership valid at the fixed fixture time. Cancelled registrations do not gain attendance records.

## Data model and API documentation

The backend uses JPA entities and Spring Data repositories, plus an ordered
`society_links` value collection owned by each society. STUDENT and ADMIN are
global roles; EXECUTIVE is scoped to one society. Memberships are separate from
applications; rejected applications may be followed by a new application, while at
most one PENDING application per student/society pair is allowed by PostgreSQL.

Application records store workflow data. `credential_verification_results` separately
stores only user/application references, purpose, result and time. Raw credentials,
presentations, SD-JWTs, private keys and full provider payloads are never persisted
in the application schema. Redis temporarily holds only the remote session metadata
needed for an in-flight presentation, not raw credentials. Renewal rows also hold
short-lived, confidential handoff metadata and private idempotency keys for recovery;
these are server-only except the member's own wallet handoff URL.

### What each credential request asks for

Every wallet request uses a fixed CredWorks disclosure profile. CredWorks asks the
wallet for one SD-JWT presentation with key binding (SD-JWT+KB), so the wallet
reveals only that profile's claims and keeps the rest of the credential hidden.

| Action | CredWorks profile | Claims disclosed |
|---|---|---|
| Sign-in | `education_sign_in` | `enrolled`, `institution_id`, `student_id` |
| Executive membership check, event check-in, voting | configured membership profile | `membership_id`, `society_id`, `member` |

The backend refuses any result whose disclosed claims or `claim_paths` differ from
the profile, including one that adds an extra claim. The frontend lists the same
claims and their purpose before showing each QR code. `DisclosureProfileTest`
holds these lists; the CredWorks client tests cover the refusals.

Pre-expiry renewal, executive approvals and the separate simulated/native provider
modes are described in [Membership renewal](docs/membership-renewal.md). Renewal is
disabled until explicitly configured. Real mode also requires a trusted original
issuance ID linked by the initial issuer; seeding never invents this association.
Story #29 remains partial pending the independent !78 merge, this integration and real-wallet acceptance.
This integration binds a confirmed real issuance only for the exact current membership
reference and term under its membership lock. Its schema uses V13 after dev's merged V12;
recheck migration allocations and applied history before merge.

Society, membership, application, vote management, ballot casting and credential
event check-in APIs are implemented. General event creation and registration remain
separate workflows. A ballot's composite foreign key prevents choosing an option
from another vote. Participation records enforce one vote per member separately
from anonymous choices. Issuance jobs preserve approval intent independently of the wallet.

### Ballot storage separation

`vote_participations` records the vote, voter and optional successful wallet verification.
It does not retain a cast timestamp. Its unique `(vote_id, user_id)` key prevents duplicate voting.
`vote_ballots` records only an independent random ID, vote and option. It has no
voter, proof, participation ID or timestamp. Casting writes both records in the
same database transaction; the existing vote lock also serializes ballot casting
with executive edits. Results count anonymous ballots, while the owner-only voted
status uses participation. A `(vote_id, option_id)` index supports vote counts and
per-option tallies without restoring identity fields.

V7 backfills participation without retaining cast timestamps and rebuilds the ballot
table with independent random IDs in shuffled insertion order. It preserves
participation, proof references and option totals. Applied migrations and the historical legacy-schema fingerprint
remain unchanged. Existing backups, WAL or previously exported data may retain the
old links. Future writes still share a database transaction, so PostgreSQL system
metadata such as `xmin` and physical row order can correlate participation and
choices. The optional verification reference also leads to a verification time.
The chosen scope for criterion 4 is separation of persisted application records
and API responses: the modeled ballot fields and supported stored-record service/API
queries do not store or expose a per-member choice mapping. The casting process
necessarily receives the caller and their choice, so a malicious application
process is not covered either. Raw-table readers and database
operators are outside this scope, even if their access is SELECT-only rather than
superuser access. This is not a guarantee of anonymity against database access or
historical copies. Keep participation and choice writes atomic so a failed cast
cannot leave a counted choice without participation, or participation without a choice.

This limit was confirmed on disposable PostgreSQL 18.6 with the actual migrations
and two synthetic post-migration cast transactions. A SELECT-only, non-superuser
reader joined the rows by vote and matching `xmin`, recovering both voter/choice
pairs despite independent IDs and no cast timestamps. This SQL-level check used
the same paired-insert transaction boundary as casting; it did not run an HTTP
wallet flow. See the PostgreSQL
[system-column documentation](https://www.postgresql.org/docs/current/ddl-system-columns.html).
V7 is provisional until checked against dev immediately before merge. Stop
application writers during this schema upgrade and deploy matching application
code together; old code still writes the removed ballot columns.

Casting and wallet-proof support use participation for duplicate checks and
verification, and save each choice in the same transaction. The nullable `castAt`
receipt field returns `null`; neither table stores a cast timestamp. Keep #27 open
until the integrated flow passes acceptance within the chosen application-level scope.

springdoc-openapi discovers existing Spring MVC controllers automatically. Development
Swagger and JSON documentation use the URLs above; production profiles disable them.
Operations are grouped by feature and describe request schemas, validation bounds,
success variants, domain errors, session authentication and CSRF requirements.
The security-owned logout endpoint and XLSX downloads are documented explicitly.
See the [API guide](docs/api.md) for authentication, the common error contract,
status codes and workflow examples. The generated OpenAPI document is the complete
endpoint reference; regression tests compare it with the actual controller mappings.
Mock seeding requires both the explicit dev profile and enabled flag. Only the mock
startup supplies that flag; persistent mode always disables it. Production blocks it.


## ERD

```mermaid
erDiagram
    users {
        uuid id PK
        timestamptz created_at
        varchar(100) display_name
        varchar(254) email UK
        varchar(128) student_id UK "nullable"
        varchar(20) status
        timestamptz updated_at
    }
    societies {
        uuid id PK
        varchar(20) category "nullable"
        timestamptz created_at
        varchar(2000) description
        varchar(150) name
        varchar(100) slug UK
        varchar(20) status
        uuid requested_by_id FK "nullable"
        uuid reviewed_by_id FK "nullable"
        varchar(500) rejection_reason "nullable"
        timestamptz updated_at
    }
    society_links {
        uuid society_id PK,FK
        integer position PK
        varchar(80) label
        varchar(2048) url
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
        varchar(50) title "nullable"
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
        uuid option_id FK
        uuid vote_id FK
    }
    vote_participations {
        uuid id PK
        uuid vote_id FK
        uuid user_id FK
        uuid verification_result_id FK "nullable"
    }
    membership_issuance_jobs {
        uuid id PK
        uuid application_id FK,UK
        uuid membership_id FK
        varchar(32) status
        timestamptz queued_at
        timestamptz valid_from
        timestamptz valid_until
    }
    users o|..o{ societies : requested_by_id
    users o|..o{ societies : reviewed_by_id
    societies ||..o{ society_links : society_id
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
    votes ||..o{ vote_participations : vote_id
    users ||..o{ vote_participations : user_id
    credential_verification_results o|..o{ vote_participations : verification_result_id
    membership_applications ||..o| membership_issuance_jobs : application_id
    memberships ||..o{ membership_issuance_jobs : membership_id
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
Student identifiers are opaque, case-sensitive strings of 1 to 128 UTF-16 code
units. Account lookup preserves them exactly, including internal spaces and case.
Surrounding JavaScript whitespace, C0/DEL controls and malformed Unicode are refused
before account access. They are not required to be zIDs. The simulated wallet
uses the same identifier rules and preserves case. The single pinned authority
makes the local identifier namespace unambiguous.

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
an existing authenticated session. Browser cooldown and request reuse are shared in
Redis. Overall outstanding-allocation and per-minute limits remain local to one backend
process; multiple replicas require shared admission state or equivalent gateway limits.

## PostgreSQL schema

| Table | Column | SQL type | Nullable | Key / reference |
| --- | --- | --- | --- | --- |
| `users` | `id` | `uuid` | No | PK |
| `users` | `created_at` | `timestamp(6) with time zone` | No |  |
| `users` | `display_name` | `varchar(100)` | No |  |
| `users` | `email` | `varchar(254)` | No | UNIQUE |
| `users` | `student_id` | `varchar(128)` | Yes | UNIQUE |
| `users` | `status` | `varchar(20)` | No |  |
| `users` | `updated_at` | `timestamp(6) with time zone` | No |  |
| `societies` | `id` | `uuid` | No | PK |
| `societies` | `category` | `varchar(20)` | Yes |  |
| `societies` | `created_at` | `timestamp(6) with time zone` | No |  |
| `societies` | `description` | `varchar(2000)` | No |  |
| `societies` | `name` | `varchar(150)` | No |  |
| `societies` | `slug` | `varchar(100)` | No | UNIQUE |
| `societies` | `status` | `varchar(20)` | No |  |
| `societies` | `requested_by_id` | `uuid` | Yes | FK -> `users.id` |
| `societies` | `reviewed_by_id` | `uuid` | Yes | FK -> `users.id` |
| `societies` | `rejection_reason` | `varchar(500)` | Yes |  |
| `societies` | `updated_at` | `timestamp(6) with time zone` | No |  |
| `society_links` | `society_id` | `uuid` | No | Composite PK; FK -> `societies.id` |
| `society_links` | `position` | `integer` | No | Composite PK |
| `society_links` | `label` | `varchar(80)` | No |  |
| `society_links` | `url` | `varchar(2048)` | No |  |
| `memberships` | `id` | `uuid` | No | PK |
| `memberships` | `expires_at` | `timestamp(6) with time zone` | Yes |  |
| `memberships` | `joined_at` | `timestamp(6) with time zone` | No |  |
| `memberships` | `status` | `varchar(20)` | No |  |
| `memberships` | `society_id` | `uuid` | No | FK -> `societies.id` |
| `memberships` | `user_id` | `uuid` | No | FK -> `users.id` |
| `roles` | `name` | `varchar(20)` | No | PK |
| `role_assignments` | `id` | `uuid` | No | PK |
| `role_assignments` | `title` | `varchar(50)` | Yes |  |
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
| `vote_ballots` | `option_id` | `uuid` | No | Composite FK (`option_id`, `vote_id`) -> `vote_options(id, vote_id)` |
| `vote_ballots` | `vote_id` | `uuid` | No | FK -> `votes.id`; composite FK -> `vote_options.vote_id` |
| `vote_participations` | `id` | `uuid` | No | PK |
| `vote_participations` | `vote_id` | `uuid` | No | FK -> `votes.id` |
| `vote_participations` | `user_id` | `uuid` | No | FK -> `users.id` |
| `vote_participations` | `verification_result_id` | `uuid` | Yes | FK -> `credential_verification_results.id` |
| `membership_issuance_jobs` | `id` | `uuid` | No | PK; future issuance operation ID |
| `membership_issuance_jobs` | `application_id` | `uuid` | No | UNIQUE; FK -> `membership_applications.id` |
| `membership_issuance_jobs` | `membership_id` | `uuid` | No | FK -> `memberships.id` |
| `membership_issuance_jobs` | `status` | `varchar(32)` | No |  |
| `membership_issuance_jobs` | `queued_at` | `timestamp(6) with time zone` | No |  |
| `membership_issuance_jobs` | `valid_from` | `timestamp(6) with time zone` | No |  |
| `membership_issuance_jobs` | `valid_until` | `timestamp(6) with time zone` | No |  |

## Constraints and indexes

| Table | Constraint / index | Definition |
| --- | --- | --- |
| `users` | `uk_user_email` | UNIQUE (`email`) |
| `users` | `uk_user_student_id` | UNIQUE (`student_id`), nullable |
| `users` | CHECK | `status IN ('ACTIVE', 'SUSPENDED')` |
| `societies` | `uk_society_slug` | UNIQUE (`slug`) |
| `societies` | CHECK | `status IN ('PENDING', 'APPROVED', 'REJECTED', 'SUSPENDED')` |
| `societies` | CHECK | `category IN ('FACULTY', 'CULTURAL', 'FAITH', 'SPECIAL_INTEREST', 'SOCIAL_JUSTICE', 'SPORT')`, nullable |
| `societies` | `idx_society_status_name` | INDEX (`status`, `name`) |
| `society_links` | PRIMARY KEY | (`society_id`, `position`) |
| `society_links` | CHECK | `position >= 0 AND position < 5`; nonblank `label` |
| `memberships` | `uk_membership_user_society` | UNIQUE (`user_id`, `society_id`) |
| `memberships` | CHECK | `status IN ('ACTIVE', 'EXPIRED', 'REVOKED')` |
| `memberships` | CHECK | `expires_at IS NULL OR expires_at > joined_at` |
| `roles` | CHECK | `name IN ('STUDENT', 'EXECUTIVE', 'ADMIN')` |
| `role_assignments` | `uk_role_assignment_scope` | UNIQUE INDEX (`user_id`, `role_name`, `society_id`) NULLS NOT DISTINCT |
| `role_assignments` | CHECK | `(role_name = 'EXECUTIVE' AND society_id IS NOT NULL) OR (role_name IN ('STUDENT', 'ADMIN') AND society_id IS NULL)` |
| `membership_applications` | `uk_application_pending` | UNIQUE INDEX (`applicant_id`, `society_id`) WHERE `status = 'PENDING'` |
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
| `vote_participations` | `uk_vote_participation_vote_user` | UNIQUE (`vote_id`, `user_id`) |
| `vote_ballots` | `idx_vote_ballot_vote_option` | INDEX (`vote_id`, `option_id`) |
| `vote_ballots` | `fk_vote_ballot_option` | FOREIGN KEY (`option_id`, `vote_id`) REFERENCES `vote_options(id, vote_id)` |
| `membership_issuance_jobs` | `uk_issuance_job_application` | UNIQUE (`application_id`) |
| `membership_issuance_jobs` | `idx_issuance_job_waiting` | INDEX (`status`, `queued_at`) |
| `membership_issuance_jobs` | CHECK | `status IN ('WAITING_FOR_HOLDER')` |
| `membership_issuance_jobs` | CHECK | `valid_until > valid_from AND queued_at >= valid_from AND queued_at < valid_until` |

## Membership credential issuance contract (H18CBANANA-12)

`MembershipCredentialIssuer` is the backend boundary for starting a membership
credential offer and reading its issuance status. It complements `VcPlatformClient`,
which verifies presentations. Approval creates the local membership and a durable
issuance preparation job. A separate owner-only delivery flow authorizes the
receiving wallet and starts an offer through the explicitly configured issuer.

Build `MembershipIssuanceRequest` from an authorized approved membership, its
society, an operator-approved credential configuration and an independently
authorized wallet key thumbprint. It contains membership and society IDs, validity
dates and an offer deadline, without a zID, name or email. Use Unix-second precision.
The configured CredWorks subject definition must be agreed before the real adapter
maps these domain fields into `claims`; this does not register a membership schema.
CredWorks offer creation also requires an exact configuration ID, recipient JWK
thumbprint, credential validity and an offer deadline no more than ten minutes away.

Generate an operation ID on the server once per deliberate issuance attempt and
persist its request before dispatch. The simulator returns the same offer for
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

Real mode uses `UnavailableMembershipCredentialIssuer` while membership issuance is
disabled. Enabling it selects the protected CredWorks issuer adapter and requires
the separate issuer configuration described below. Missing configuration prevents
startup rather than issuing simulated success. The delivery service authorizes and
binds the holder, persists issuance attempts and reconciles uncertain outcomes.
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

Flyway migration `V11__founder_membership_issuance.sql` preserves existing
application jobs while adding the founder source and its constraints. V11 follows
the V10 identifier migration. Both versions are independently merged into dev.
Never append new DDL to applied migrations. Hibernate validates the resulting
schema without changing it.

Executive roles, identifier compatibility, founder issuance, wallet delivery,
renewal and its initial-receipt bridge are present in this checkout. The current
Flyway tip is V15; renewal remains V13. Preserve applied versions/checksums. See
[runtime setup and evidence](docs/membership-runtime.md) for outstanding live-wallet
and independent-teammate checks.

The job starts at `WAITING_FOR_HOLDER`, not `PENDING` or `ISSUED`. Approval does not
call the wallet service, require an Android device, or invent a recipient key. A
wallet outage therefore cannot undo approval. The table contains relational IDs,
state and dates only, not wallet links, credentials, zIDs or holder keys. Flyway
creates or upgrades this table before Hibernate validation. Do not manually apply
the superseded standalone SQL file. Existing approvals are not automatically backfilled.

`MembershipCredentialService` dispatches only after checking the authenticated
wallet holder and current membership term, then committing an immutable attempt
and a sending marker. It preserves uncertain outcomes instead of blindly repeating
an offer POST. Owner-only `/me/membership-credentials` endpoints list local status,
start an offer and refresh its status; the dashboard provides the wallet handoff.
Old queued terms cannot issue a credential for a renewed or revoked membership.
Real wallet receipt and compatibility remain acceptance work, so the story stays open.

The merged `V12__membership_issuance_attempts.sql` migration creates the durable
issuance-attempt store after the founder migration. Preserve its filename and SQL.
It also freezes each attempt's credential reference
and source term, so a successful receipt can seed renewal only for that exact
membership reference and term. The renewal integration must preserve its rotating
reference implementation and persist the trusted link under the membership lock.
See [the integration contract](docs/membership-issuance.md#renewal-integration).

### Configure the membership issuer separately

With `VC_MODE=credworks`, leave `MEMBERSHIP_ISSUANCE_ENABLED=false` until the
operator approves the membership definition, adoption and issuer runtime. To enable
real issuance, set all of the following in the private `.env`:

- `MEMBERSHIP_ISSUANCE_MANAGEMENT_URL` and `MEMBERSHIP_ISSUANCE_MANAGEMENT_TOKEN`:
  the generic membership issuer's protected management connection.
- `MEMBERSHIP_CONFIGURATION_ID`: its approved membership credential configuration.
- `MEMBERSHIP_ISSUER_ORIGIN`: the pinned HTTPS public origin used in wallet offers.
- `MEMBERSHIP_ISSUANCE_ENABLED=true`.

Education sign-in continues to use `VC_MANAGEMENT_URL` and `VC_MANAGEMENT_TOKEN`.
Issuance never falls back to those credentials. H18CBANANA-74 requires dedicated
Membership issuer/verifier origins, state and credentials separate from Education.
Initial membership issuance and renewal use that same dedicated issuer.
The public issuer origin can differ from its private management URL. Do not expose
the private connection, tokens, raw credentials or capabilities in tickets or logs.

## Project structure

Prepare an offline operator proposal for the three-claim membership contract with
the [membership runtime handoff guide](docs/membership-runtime-handoff.md).

The executive membership proof flow, API, separate verifier configuration and
remaining real-wallet acceptance are documented in [Membership proof](docs/membership-proof.md).
Shared capacity, expiry, backoff and restart-loss behaviour are documented in
[Dedicated membership runtime](docs/membership-runtime.md#session-capacity-expiry-and-recovery).

Executives can check attendees in under **My society > Event check-in**. The
wallet proof, event eligibility, duplicate handling, attendance API and local demo
steps are documented in [Event check-in](docs/event-check-in.md).

- `backend/`: Spring Boot controllers, services, entities, repositories, VC adapters,
  Flyway migrations and JUnit tests.
- `frontend/`: Next.js portal, shared TypeScript components and Vitest tests.
- `compose.yaml`, `compose.mock.yaml`, `compose.test.yaml`: full-stack, mock-only
  override and isolated verification services.
- `scripts/docker-mock.sh`, `scripts/docker-persistent.sh`: the two supported startup workflows.
- `scripts/docker-tests.sh`: isolated backend verification.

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
for later dispatch. The delivery service rechecks eligibility before dispatch and
coordinates its immutable attempt with the sending marker. The eligibility check
itself does not change stored state or make an issuer call.

## Time and date policy

Store business timestamps as UTC instants. Services and VC adapters use the shared
Spring `Clock` bean from `ClockConfig`; its default is `Clock.systemUTC()`. Tests can
replace that bean to exercise exact expiry and calendar boundaries without sleeping.

Membership applications, review decisions, Sydney year-end membership terms,
membership expiry, issuance eligibility and Redis sign-in coordination already use
this clock. The remaining reconciliation makes sign-in verification records and VC
bean wiring use it too. Verification timestamps retain PostgreSQL microsecond precision.

`User.createdAt` / `updatedAt` and `Society.createdAt` / `updatedAt` deliberately use
wall time in JPA lifecycle callbacks. They describe when application data was saved,
not credential verification, membership validity, cooldowns or eligibility. Society
profile edits also touch `updatedAt` so changing only its links updates the parent
record. These persistence timestamps are not controlled by a fixed business clock;
do not use them to decide expiry or access.

Date labels in sign-in, applications, membership, dashboard and society flows reuse
`frontend/src/lib/dates.ts`, with locale `en-AU` and timezone `Australia/Sydney`.
Format the complete API instant directly; do not strip its offset or derive the
calendar year in the browser's timezone. Sydney daylight saving is handled by `Intl`.
The backend clock stays in UTC; Sydney rules apply when deriving a business calendar
date or displaying one.

The reconciliation is covered by `UserServiceAccountTest`, `VcPlatformConfigTest`,
`MembershipIssuanceConfigTest` and frontend date/sign-in regressions. Existing
membership boundary tests and the profile links-only timestamp test remain in place.

## Git workflow

`dev` is the integration branch. Create feature and fix branches from the latest
`origin/dev`, include the Jira key in their names and commits, and target their MRs
at `dev`. Every merge needs peer review and passing CI.

`main` is reserved for demo releases through a reviewed MR from `dev` to `main`.
If changes have landed only on `main`, restore them to `dev` through an integration
MR without rewriting history. Do not push directly to either shared branch.

The `merge-request-target` CI job rejects feature and fix MRs targeting `main`.
A Maintainer must enable **Pipelines must succeed** for this to block merges.

## Credential failure coverage (H18CBANANA-36)

The portal must refuse every kind of failed credential and never treat a failure as success. Each case below
has an automated test that runs in `backend-check` on every merge request. In the report each parameterised
test is named after its case, for example `wrong society: the membership does not exist`.

| Case | Sign-in | Membership proof | Check-in | Voting |
|---|---|---|---|---|
| Expired | `SignInRefusalTest`, `RefusalCodesTest` | `MembershipProofCredentialFailureTest`, `MembershipProofServiceTest` | `EventCheckInCredentialFailureTest`, `EventCheckInIntegrationTests` | `VotingProofCredentialFailureTest`, `VotingProofServiceTest` |
| Revoked | `SignInRefusalTest`, `RefusalCodesTest` | `MembershipProofCredentialFailureTest`, `MembershipProofServiceTest` | `EventCheckInCredentialFailureTest`, `EventCheckInIntegrationTests` | `VotingProofCredentialFailureTest`, `VotingProofServiceTest` |
| Wrong society | not applicable (an identity credential is not tied to a society) | `MembershipProofCredentialFailureTest` | `EventCheckInCredentialFailureTest`, `EventCheckInIntegrationTests` | `VotingProofCredentialFailureTest`, `VotingProofServiceTest` |
| Untrusted issuer | `SignInRefusalTest`, `CredWorksVcPlatformClientTest` | `MembershipProofCredentialFailureTest`, `CredWorksMembershipProofClientTest` | `EventCheckInCredentialFailureTest` | `VotingProofCredentialFailureTest` |
| Tampered | `SignInRefusalTest` | `MembershipProofCredentialFailureTest`, `CredWorksMembershipProofClientTest` | `EventCheckInCredentialFailureTest`, `EventCheckInIntegrationTests` | `VotingProofCredentialFailureTest` |
| Replayed | `SignInRefusalTest`, `AuthServiceTest`, `RedisSignInCoordinatorTest` | `MembershipProofCredentialFailureTest`, `RedisMembershipProofStoreTest` | `EventCheckInCredentialFailureTest`, `EventCheckInIntegrationTests`, `EventCheckInServiceTest` | `VotingProofCredentialFailureTest`, `BallotServiceTests` |
| Timed out | `SignInRefusalTest`, `CredWorksVcPlatformClientTest` | `MembershipProofCredentialFailureTest`, `RedisMembershipProofStoreTest` | `EventCheckInCredentialFailureTest`, `EventCheckInServiceTest` | `VotingProofCredentialFailureTest` |

Check-in (#23) and voting (#27) are built, and each has its own failure test next to this table:
`EventCheckInCredentialFailureTest` and `VotingProofCredentialFailureTest`. Both mock the wallet provider, so they prove
the portal refuses or expires the check before anything is admitted or recorded. They do not exercise a real wallet.
The end-to-end wallet flow is checked separately, once the issuer and verifier configuration is approved.

Voting adds three more refusals that sit next to the credential check, tested in `BallotServiceTests` and
`VotingProofServiceTest`: a ballot with no wallet proof, a proof that belongs to another vote, and a credential that
belongs to another member.

To read the results, open a merge request's **Tests** tab (GitLab builds it from the JUnit files the CI job
uploads) or `backend/build/reports/tests/test/index.html` after a local run.

## Credential check log (H18CBANANA-34)

Every finished credential check is appended to `credential_check_log`: when, what for, which society or event, the
result (`PASSED` or `REFUSED`) and a reason code. No claim values, student IDs or tokens are stored, and a database
trigger blocks UPDATE, DELETE and TRUNCATE. Admins read it at `GET /admin/credential-checks` with filters; executives
read only their own society at `GET /executive/societies/{societyId}/credential-checks`.

| Action | Recorded by | When |
|---|---|---|
| `SIGN_IN` | `AuthService` | the sign-in poll that finishes the request |
| `MEMBERSHIP_ELIGIBILITY` | `MembershipProofService` | the poll that finishes an executive's membership check |
| `EVENT_CHECK_IN` | `EventCheckInService` | the poll that finishes a door check: admitted or already checked in is `PASSED`, a refusal is `REFUSED` |
| `VOTING_ELIGIBILITY` | `VotingProofService` | the voter's wallet check finishing: a recorded proof is `PASSED`, a refusal is `REFUSED` |

- No user is stored (H18CBANANA-71, V17): the log answers "what was checked, where and what happened", not "who".
  `event_id` is set for check-in only. Attendance and voting participation are recorded in their own tables.
- Each finished check is logged once, by the poll that finishes it. Polling again for a completed door decision is
  answered from the stored result and not logged again. A fresh membership re-verification is a new check and is
  logged, because current state is rechecked, not cached.
- Pending, unavailable and expired answers are not logged, because they say nothing about the credential. A failed
  log write is reported as an error line and never blocks the check.
- Revocations are not credential checks and are not in this log yet.

## Data retention (H18CBANANA-71)

The policy, the data inventory and the open decisions are in [docs/data-retention.md](docs/data-retention.md). What is
implemented:

- **Ended memberships.** `MembershipRetentionService` removes memberships that ended more than a set number of months
  ago, with their issuance and renewal records, and keeps only a count per society and year in
  `ended_membership_counts`. It is off by default. Enable it with `RETENTION_ENDED_MEMBERSHIPS_ENABLED=true`; the
  period is `RETENTION_ENDED_MEMBERSHIPS_MONTHS` (12, the client's "about 12 months"). Suspended societies are never
  touched. A returning student applies again and gets a new membership.
- **Credential check log.** It no longer stores a user. The V17 migration cleared the old values.

## GitLab CI

Merge request updates, default-branch and dev-branch pipelines run backend checks
against fresh PostgreSQL and Redis services. Frontend checks run npm installation,
ESLint, Vitest with `CI=true`, and a production build. A failed check fails its job
and pipeline. A Maintainer must enable **Settings > Merge requests > Merge checks >
Pipelines must succeed** to block merging failed pipelines, and must not treat a
skipped pipeline as success. A compatible Linux container runner is required.
