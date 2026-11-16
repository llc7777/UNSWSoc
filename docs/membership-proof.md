# Membership proof (H18CBANANA-20)

An executive opens **My society > Manage > Verify membership** and starts a check.
The page explains the three requested claims before showing the wallet QR/link:
`membership_id`, `society_id` and boolean `member`. It does not request a name or
student number. A result confirms membership at that check's time only. Voting,
attendance and other later actions must perform their own current authorization.

[Event check-in](event-check-in.md) uses this verifier configuration with its own
event-bound requests and transactional attendance decision. A result from this
membership-only screen cannot be submitted to admit someone to an event.

## Modes and operator configuration

`MEMBERSHIP_PROOF_MODE=disabled` is the default. Starting a check returns 503 until
an operator explicitly chooses `simulated` or configures `credworks`. Neither a
missing setting nor an upstream outage switches real verification to simulation.

For demonstrations, set `MEMBERSHIP_PROOF_MODE=simulated` in the private `.env`
and restart the backend. The page displays a TEST MODE banner and offers existing
test members and credential outcomes. A valid simulated answer still checks the
local membership, dates, account and society. Simulation is not real acceptance.

For real verification, use the separate generic scalar membership verifier, not
the Education sign-in runtime. Obtain the private starter/runtime and approved
configuration from the operator. No purchased domain is required. Set the
`MEMBERSHIP_PROOF_*` settings listed in `.env.example`:

- Management URL and private management token for that verifier.
- Configuration ID, profile, credential type, definition ID and definition version.
- Registered issuer and verifier DIDs and their exact JWK SHA-256 thumbprints.

The registered profile must disclose exactly the three fields above, at
`credentialSubject.membership_id`, `credentialSubject.society_id` and
`credentialSubject.member`. A demo profile disclosing only `member` cannot bind a
proof to the requested society and is insufficient. UUID references must be
strings and `member` must be boolean true. The student needs a wallet credential
issued under that same definition. Story #12 supplies the issuance prerequisite.
The verifier must validate holder binding, credential validity and status before
returning its protected evidence. HTTPS is required except for a local runtime.

The adapter targets the retained-result contract in the
[CredWorks runtime documentation at revision 239edc2](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/apps/partner-runtime/openapi.json).
Result POSTs may be repeated with the same bearer token, session capability and
empty body while valid. Older read-once runtimes cannot establish retry acceptance.
HTTP 408 request deadlines, rate limits and provider outages keep the same request
available for retry; they are not credential refusals.
Provider `404`/`410` ends the request as `EXPIRED / PROVIDER_SESSION_LOST`, allowing
an explicit fresh ceremony after restart. It grants no permission and records no
credential refusal. `MEMBERSHIP_PROOF_MAX_OUTSTANDING` (default 80, maximum 100)
includes retained and ambiguous allocations. Starts may return `429`/`503` with
`Retry-After` during admission/backoff. See [the pinned session limits](membership-runtime.md#session-capacity-expiry-and-recovery).
Do not link this proof result to issuance in another service while it is being used.

## API and lifecycle

All paths are below `/societies/{societyId}/membership-proofs`. Requests require
an active signed-in executive of an approved society and the normal CSRF header.
Sessions belong to that exact executive and society. Responses use `no-store`.

| Request | Response |
| --- | --- |
| `POST /` | `requestId`, `walletUri`, `requestedClaims`, `expiresAt`, `simulated` |
| `POST /{requestId}/result` | `requestId`, `status`, `reasonCode`, `simulated`, `verifiedAt` |
| `POST /{requestId}/simulate` | Same result shape; body is `{ "membershipId": "uuid", "outcome": "VALID" }`. Available only in explicit simulated mode. |

Statuses are `PENDING`, `VERIFIED`, `REFUSED`, `EXPIRED` and `UNAVAILABLE`. A provider
freshness failure is labelled validity/freshness failure, and a status failure is
labelled credential status failure. Neither proves a specific expired/revoked cause.

The browser sends local request IDs only. Provider session IDs, capabilities,
management credentials and raw proof payloads remain on the backend. Redis stores
short-lived sessions and fences concurrent allocation and polling across backend
instances. Starting again resumes a pending session; after a terminal result it can
create a fresh check, subject to the allocation cooldown. A new check supersedes
the prior one for that executive and society. Old or expired IDs cannot authorize
anything. No database migration is introduced.

Every successful read validates correlated provider evidence, trust pins, exact
claims and freshness, then reads the current local membership/account/society. It
requires the matching society, ACTIVE membership and account, APPROVED society,
joined date already reached and expiry not reached. A previous VERIFIED response
is not cached as ongoing permission. A lost provider response is retried using the
same protected session credentials, without allocating another remote request.

The page polls one result at a time, backs off temporary failures from 2 to 30
seconds, honors supplied `Retry-After`, and asks the server after the displayed deadline
instead of inferring a result from its own clock. An outage never shows success.
Automatic retries stop shortly after expiry; a manual status check is available.

## Remaining real acceptance

Application tests and explicit simulation do not complete the real-wallet check.
With the private runtime and approved membership definition configured, record:

1. A real Android wallet accepts the QR/link and shares only the three claims.
2. A valid credential confirms a current member of the requested society.
3. Wrong-society, expired, revoked, malformed and untrusted evidence is refused.
4. Account suspension, local expiry/revocation and society suspension prevent a
   subsequent verification even after an earlier success.
5. A dropped result response is safely recovered by retrying the same session;
   a provider outage cannot produce VERIFIED.
6. Another user or society cannot read the request, and a fresh student check
   does not reuse the previous student's proof.

Record the runtime revision, approved configuration and results without copying
tokens, capabilities, credential payloads or student details into logs or tickets.
Keep #20 open until peer review, merge and these acceptance limits are recorded.
