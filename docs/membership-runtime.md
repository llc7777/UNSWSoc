# Dedicated membership runtime (H18CBANANA-74)

Owner: Sangyeon Kim. Reviewer: Alfonso Kim. Allocation: 9 November 2026,
19:00–20:00 AEDT team call, recorded in Jira on 12 November. The 10 November
schema and 13 November integration dates are targets, not completion evidence.

**Status: automated verification available; live runtime, wallet and teammate
acceptance outstanding.** The private client starter, allocated origins and original
#66 handoff are not in this checkout. Obtain these from Agam/the operator before
enabling real mode. Offline or simulated checks cannot mark this story Done.

## Setup and non-secret provenance

1. Obtain the supplied starter through the authenticated team handoff. Keep its
   archive and secrets outside Git. Confirm its SHA-256 and source revision with
   the operator; a self-computed checksum alone does not authenticate a download.
2. Use the allocated **membership issuer and membership verifier** HTTPS origins.
   Keep Education's identities, origins, configuration and state separate. Use
   independent starter directories, Compose projects, state volumes and management
   ports. Follow the supplied starter's launch instructions; this repository does
   not invent unpublished starter flags or identities.
3. Confirm actual image IDs/source revision, public DIDs/JWK thumbprints and health
   with the operator. Public wallet origins must reach the assigned runtimes.
   Keep management access private. Follow the [definition handoff](membership-runtime-handoff.md)
   for definition registration, issuer adoption and verifier grant. Disclose exactly
   `membership_id`, `society_id` and boolean `member`.
4. Configure the existing private `.env` groups below. Pin renewal to
   `239edc2278835685da1c7bbae64a2cbd50885ed6`. Initial membership issuance and renewal
   share the dedicated issuer; proof uses the dedicated verifier. Issuer and verifier
   configuration IDs may differ. Do not reuse Education's runtime/token.
5. Copy `config/membership-runtime.example.json` to an ignored private location,
   such as `.local-tools/membership-runtime.json`. Replace all placeholders with
   authenticated operator values, archive checksum and actual image IDs. The
   example contains no allocated origins or runnable identities.

| Environment group | Purpose |
| --- | --- |
| `VC_*` | Existing Education sign-in, with `VC_MODE=credworks` for live operation. |
| `MEMBERSHIP_ISSUANCE_ENABLED=true`, `MEMBERSHIP_ISSUANCE_*`, `MEMBERSHIP_CONFIGURATION_ID`, `MEMBERSHIP_ISSUER_ORIGIN` | Dedicated issuer and approved initial-issuance configuration. |
| `MEMBERSHIP_PROOF_MODE=credworks`, other `MEMBERSHIP_PROOF_*` | Dedicated verifier, approved profile/definition/type/version and exact trust pins. |
| `MEMBERSHIP_RENEWAL_MODE=credworks`, other `MEMBERSHIP_RENEWAL_*` | Same dedicated issuer/token/configuration and pinned native renewal revision. |
| `MEMBERSHIP_PROOF_MAX_OUTSTANDING=80` | Shared portal admission budget, range 1–100. |

Management URLs require HTTPS except literal loopback development addresses.
`127.0.0.1` inside the backend container means that container, not the host. Provide
a reachable protected TLS endpoint for Docker; do not disable TLS validation or
publish secrets to reach a host starter. Public origins and management URLs may
differ. Exact keys and safe defaults are in [.env.example](../.env.example).

With Node.js 24 or newer, run from the repository root:

```sh
node scripts/membership-runtime.mjs check --env-file .env --manifest .local-tools/membership-runtime.json --starter-archive /absolute/private/client-starter.zip --out .local-tools/membership-runtime-report.json
```

Use the actual archive path and a new report filename. The command works in Git
Bash, macOS/Linux Bash or PowerShell with suitable paths. It validates separation,
selectors, pins, revision and checksum, and writes only allowlisted non-secret
provenance. It never prints private URLs, tokens or environment contents and refuses
to overwrite a report. Keep actual manifests/reports protected; commit only the example.

This is an **offline preflight**. Image IDs/revision are supplied metadata, not an
inspection of running images. It does not verify registration, grants, runtime
health or wallet compatibility. Its live, wallet and teammate acceptance flags
are explicitly `false`. Record independent runtime/image checks alongside it.

## Session capacity, expiry and recovery

The pinned [verifier source](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/apps/partner-runtime/src/sessions.ts)
defines **100 sessions**, requests of **at most 120 seconds**, and retirement **120 seconds after
request expiry**. Completed sessions still count until retirement. Reconcile these
source-verified values with #66 when its original handoff is supplied; that document
has not been reviewed here.

`MembershipSessionAdmission` uses atomic Redis scripts to share one budget across
executive membership checks, event check-ins, voting proofs and backend instances
using the same namespace/verifier URL. Completed and ambiguous allocations remain
counted for at least 240 seconds; confirmed expiries can extend reservations.
Changing tokens/configuration IDs cannot create a new budget. Separate namespaces
or installations do not share this budget; provider capacity remains authoritative.

- Local exhaustion returns `429` with `Retry-After` until a slot retires. Provider
  `429 SESSION_CAPACITY` starts shared backoff of 2, 4, 8, 16, then at most 30 seconds.
  Starts during backoff return `503` with `Retry-After`. Creation POSTs are not
  automatically repeated.
- Admission Redis null results, connection failures and timeouts return `503` with
  `Retry-After: 2`, including reservation confirmation and capacity bookkeeping.
  Failure handling does not release reservations or substitute process-local state.
  A failed reservation never sends a provider session-creation POST.
- Temporary result failures (`408`, `429`, `5xx`, network loss) return workflow
  `UNAVAILABLE`, keeping the same request/capability. The browser reads one result
  at a time with 2–30-second backoff and honors supplied `Retry-After`. Pending
  progress resets the delay; a failed read never allocates another ceremony.
- Retained results can be re-read using the same bearer, capability and empty body.
  Retention does **not** extend evidence validity. Every successful read rechecks
  exact deadlines, pins, the current reference and local permissions.
- Backend restarts recover Redis request/binding state. A verifier restart may lose
  its in-memory session. Provider `404`/`410` ends the portal request as
  `EXPIRED / PROVIDER_SESSION_LOST`, with no credential-refusal audit, attendance or
  voting permission. The user must explicitly start a fresh check.
- These are verifier-session limits. Issuance/renewal have their own contracts.
  Renewal retains its existing durable dispatch/idempotency key; never replace
  recovery with a blind retry of a non-idempotent initial-offer POST.

## Database and startup behaviour

The two supported commands are in [README](../README.md). Mock startup resets only
this checkout's labelled mock PostgreSQL/Redis volumes. Persistent startup keeps
its volumes and never seeds. Neither launches or resets external Education or
Membership runtimes. A mock reset generates new membership IDs, so credentials
issued for old fixtures cannot prove membership in the reset database.

Current schema tip: **V15**. V12 stores immutable issuance attempts; V13 stores
renewal/reference rotation; V14/V15 add vote/event features. This story changes no
tables and adds no competing migration version. Fresh migration and V7/V9/V12
upgrade tests use PostgreSQL 18. Preserve applied filenames/checksums, back up
persistent data and do not use a reset or Hibernate `update` to bypass validation.

## Live and independent acceptance

Repeat these checks on fresh data and a migrated copy of existing data, using
synthetic identities. Attach sanitized evidence and the review/submission link to
Jira before Done. See [the verification record](verification/H18CBANANA-74.md).

| Case | Required observation |
| --- | --- |
| Initial receipt | Supported Android wallet receives the credential; a trusted real receipt binds the current reference/term. |
| Renewal | Offer/awaiting receipt does not activate. Confirmed receipt, retired predecessor and active successor rotate the reference and extend expiry once. |
| Current-reference proof | New reference verifies; predecessor fails. A pre-rotation proof cannot authorize a later ballot/check-in. |
| Capacity/lost result | Wait on capacity errors; recover the same retained result while valid without a second creation or business effect. |
| Provider restart | Missing session expires without attendance/ballot; an explicit fresh ceremony works after recovery. |
| Portal reset/restart | Persistent IDs/data survive; mock reset removes its sentinel, regenerates fixtures and leaves the persistent sentinel intact. External runtime state is unchanged. |
| Independent teammate | A second teammate follows this guide and authenticated handoff on a clean checkout. Record name/date/OS, non-secret runtime/image/configuration IDs and results. |

The owner cannot supply an independent teammate's execution result on their behalf.
