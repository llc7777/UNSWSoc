# H18CBANANA-74 implementation and verification record

Execution date: 14 November 2026 (Asia/Seoul; Docker logs use UTC).
Base: `origin/dev` at `57b191f`. Owner: Sangyeon Kim. Reviewer: Alfonso Kim;
no approval or independent-teammate run is asserted by this record.

Allocation source: 9 November 2026, 19:00–20:00 AEDT team call, recorded in Jira
12 November. The 10/13 November milestones were targets. This record is test
evidence, not a claim that those deadlines or live acceptance were met.

## Changes in this work

| Area | Implementation |
| --- | --- |
| Provider capacity | `MembershipSessionAdmission`: atomic Redis reservations shared by membership proof, check-in and voting; retained/ambiguous calls count; configurable 1–100, default 80. |
| Capacity/backoff | Provider `SESSION_CAPACITY` starts shared capped backoff. Admission returns `429`/`503` with `Retry-After`; no blind session-creation retry. |
| Restart loss | `CredWorksMembershipProofClient` maps provider `404`/`410` to `EXPIRED / PROVIDER_SESSION_LOST`. All three services end that request without adding attendance/voting permission or a credential-refusal audit. |
| Browser recovery | `createProviderBackoff` and `ApiError.retryAfterSeconds` support bounded same-request reads. Membership proof, voting, check-in and renewal use it. Voting no longer treats temporary `UNAVAILABLE` as a final refusal. |
| Configuration/provenance | `scripts/membership-runtime.mjs`, manifest example and tests check dedicated scopes, pin, selectors and authenticated archive checksum without outputting secrets. Offline report explicitly does not claim live/wallet/teammate success. |
| API documentation | Proof/check-in/voting start operations document conditional `Retry-After` headers; result descriptions document provider restart loss. OpenAPI regression checks cover all three. |
| Team documentation | README and issuance/proof/renewal/handoff guides link corrected setup. Outdated pending merge/migration instructions removed. No existing migration was edited or renumbered. |

Existing receipt-confirmed renewal, predecessor retirement, reference rotation,
transactional duplicate prevention and V7/V9/V12 migration tests were inspected
and re-executed. They are reused work, not new implementations by this task.

## Executed automated checks

| Command | Result |
| --- | --- |
| `bash scripts/docker-tests.sh` | PASS: 979 backend test invocations; PostgreSQL 18, Redis 8; `clean check build`, Checkstyle, compilation and packaging successful. |
| `npm test -- --run --maxWorkers=2` in `frontend` | PASS: 388 tests in 45 files. Includes same-ceremony voting recovery after `UNAVAILABLE`/`Retry-After`, no second start. |
| `npm run lint` in `frontend` | PASS. |
| `npm run build` in `frontend` | PASS: production build and type checks. |
| `node --test scripts/tests/membership-definition.test.mjs scripts/tests/membership-runtime.test.mjs` | PASS: 17 tests on Windows and in `node:24-bookworm-slim`. |
| `bash scripts/tests/docker-ownership.sh` | PASS: foreign container/volume/mount refusal, exact mock volume scope and persistent reset refusal. |
| `bash scripts/tests/docker-test-exit.sh` | PASS: backend failure propagation and report cleanup path. |
| Compose `config --quiet`, both modes | PASS. Expanded configuration/secrets were not printed. |

The first host helper run exposed an existing POSIX permission-bit assertion on
Windows. The test now checks those bits on POSIX only; content, validation and
overwrite/refusal tests still run on Windows. All 17 checks pass on both platforms.
The initial helper failure is not reported as a successful run.

Ignored local execution logs: `.local-tools/task74-backend-final.log`,
`task74-frontend-tests.log`, `task74-frontend-lint.log`, `task74-frontend-build.log`,
`task74-operator-tests.log` and `task74-operator-docker-tests.log`. JUnit XML/HTML
are under `backend/build/test-results/` and `backend/build/reports/`. Attach sanitized
CI/review artifacts to Jira; these ignored paths are local evidence, not submitted links.

Relevant backend coverage includes:

- `MembershipSessionAdmissionTest`: concurrent cross-instance capacity, retained
  and uncertain reservations, retirement, shared capped backoff, independent runtime
  scopes and invalid limits.
- `CredWorksMembershipProofClientTest`: no repeated creation POST on provider
  capacity, retained-result recovery, missing/expired provider session handling.
- `MembershipProofCredentialFailureTest`, `VotingProofCredentialFailureTest`,
  `EventCheckInServiceTest`: restart loss produces no credential refusal/permission/
  attendance and completes only the fenced request.
- `MembershipRenewalProviderTests` / `MembershipRenewalTests`: confirmed receipt,
  predecessor retirement, uncertain response replay, real initial-receipt linkage,
  current-reference checks and stale/pre-rotation proof refusal. These use controlled
  provider responses, not a physical wallet or deployed private starter.
- `DatabaseMigrationTests`: fresh migration and V7/V9/V12 upgrades preserve existing
  row fingerprints, apply V13 in order and validate the current schema.

## Executed portal startup/reset check

Exported the validated source at `ca3215e` into an ignored, unique
`.local-tools/task74-portal-*` checkout. Used generated credentials, six free loopback
ports and explicit simulated credential modes. Ran the unmodified
`bash scripts/docker-mock.sh` twice and `bash scripts/docker-persistent.sh` twice,
with a complete persistent stop/start between its runs. The isolated project
suffix was `112bfd3a2f94`; the active developer checkout was not reset.

| Observation | Actual result |
| --- | --- |
| First mock startup | PASS: schema V15, six seeded users, portal and proxied `/api/internal/ready` HTTP 200. |
| First persistent startup | PASS: no seeded users; portal and proxied readiness HTTP 200. |
| Persistent stop/start | PASS: inserted synthetic user's full-row fingerprint unchanged; Redis sentinel preserved. |
| Mock reset | PASS: mock user/Redis sentinels removed, six users reseeded; persistent fingerprint and Redis sentinel unchanged. |
| Cleanup | PASS: removed only the two labelled temporary projects/volumes after checking ownership. |

Execution log: `.local-tools/task74-startup.log`; local harness:
`.local-tools/task74-verify-startup.sh`. The harness refuses a path outside its
temporary checkout prefix and verifies ownership before cleanup. This is a
simulated portal-stack check, not an external runtime/device/teammate acceptance run.

## Acceptance status

| Requirement | Status / remaining evidence |
| --- | --- |
| Dedicated Membership issuer/verifier using supplied starter/allocated origins | Configuration separation and offline preflight implemented. **Pending:** authenticated starter, actual assigned origins/image IDs and running dedicated pair. |
| Receipt, retirement and current-reference proof on clean/existing data | Automated PostgreSQL/provider-contract tests pass. **Pending:** live supported-wallet run on both data paths. |
| Compatible migrations | Existing versioned schema through V15 validated; no DDL needed for these changes. Applied migrations unchanged. |
| Second teammate follows setup | Corrected guide and non-secret record template supplied. **Pending:** actual second teammate's name/date/OS/results and review link. |
| #66 limits, expiry, capacity/backoff/recovery/restart-loss | Implemented/tested against pinned upstream source (100 sessions; 120-second request plus 120-second retirement). **Pending:** reconcile original #66 handoff and record live provider results. |
| No duplicate check-ins/votes | Existing PostgreSQL concurrency/idempotency coverage passes; new restart-loss tests create neither permission nor attendance. **Pending:** live provider/device overlap checks. |

The private starter, real origins, original #66 document and independent teammate
evidence were requested but were not supplied during this execution. No endpoint,
registration, wallet receipt, external runtime startup or teammate result was invented.
Keep this issue In Progress until those acceptance items and review are attached.

## Review follow-up (17 November 2026)

Merged the two outstanding `origin/dev` commits through `e5fba04`, preserving
history. Dev already removes tracked local tooling instructions. The owner's
private `AGENTS.md` contents were backed up and restored byte-for-byte after sync;
neither those contents nor their local backup are tracked. `.gitignore` also covers
lowercase `agents.md` for case-sensitive checkouts.

All three admission scripts now reject a null Redis result or `DataAccessException`
(including connection failures and query timeouts) with `503 / SERVICE_UNAVAILABLE`
and `Retry-After: 2`. Failure handling does not release reservations or fall back
to process-local capacity. A reservation failure prevents the provider creation POST.

Before the fix, the ten new regression cases failed: nine HTTP checks covering
reservation/confirmation/capacity against null/connection/timeout outcomes, plus
one check that admission failure makes no provider request. The HTTP cases use the
application's real `GlobalExceptionHandler` and `RequestIdFilter` with a test-only
controller, checking status, retry header, safe JSON and no internal error disclosure.
They do not claim a full deployed-portal Redis-outage exercise.

After the fix, local verification passed:

| Command | Result |
| --- | --- |
| `bash scripts/docker-tests.sh` | 989 tests across 90 suites; failures/errors/skips all 0. Checkstyle and `clean check build` passed with PostgreSQL 18 and Redis 8. |
| `npm test -- --run --maxWorkers=2` in `frontend` | 388 tests across 45 files passed. |
| `npm run lint` and `npm run build` in `frontend` | Both passed with `CI=true`. |
| `node --test scripts/tests/membership-*.test.mjs` in `node:24-bookworm-slim` | 17 passed. |
| `bash scripts/check-mr-target.sh` | Passed with the current feature branch targeting `dev`. |
| `bash scripts/tests/docker-ownership.sh` and `bash scripts/tests/docker-test-exit.sh` | Both passed. |

Ignored local logs: `.local-tools/task74-followup-before.log` records the ten
expected pre-fix failures; `task74-followup-backend.log`,
`task74-followup-frontend-{lint,tests,build}.log` and `task74-followup-operator-tests.log`
record final successful runs. JUnit/HTML results were copied to `backend/build`
before the isolated verification containers and volume were removed.

GitLab CI itself has not been rerun: these changes have not been pushed. The local
verification commands mirror its backend, frontend, helper and MR-target checks.
