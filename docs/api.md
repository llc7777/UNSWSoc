# Backend API guide

The development Swagger UI is available at `/swagger-ui/index.html` and the generated
OpenAPI JSON at `/v3/api-docs`. Use the backend ports listed in the root README.
Production profiles disable both. Controllers and DTOs generate the endpoint,
parameter and schema reference; this guide explains the shared request contract.

Backend paths have no `/api` prefix. The frontend uses `/api/...`, which Next.js
proxies to the corresponding backend path. Swagger calls the backend directly.

## Sessions and CSRF

Authentication uses a server-side Redis session cookie, normally `JSESSIONID`.
The cookie name can be configured and is reflected in OpenAPI. There is no bearer
JWT login. Cookies are HttpOnly; browser requests must include credentials.

1. Call `GET /auth/csrf`. Its `204` response sets the JavaScript-readable
   `XSRF-TOKEN` cookie and has no body.
2. On POST, PUT, PATCH and DELETE requests, send that cookie's value in the
   `X-XSRF-TOKEN` header. Include cookies on the request. This also applies to
   anonymous sign-in requests.
3. Call `POST /auth/signin/start`, complete the wallet handoff and poll
   `POST /auth/signin/result` with the returned request ID from the same browser.
4. After successful sign-in, use the rotated session cookie and re-read the refreshed
   CSRF cookie. An old CSRF token is not valid for the new session.
5. `POST /auth/logout` invalidates the session and returns `204` without a body.
   It requires CSRF and is idempotent, including when already signed out.

In OpenAPI, `sessionCookie` and `csrfToken` in the same security requirement are
both required. Sign-in uses only `csrfToken`. `GET /auth/csrf` and
`GET /internal/ready` need neither. `/simulated-wallet/{requestId}` exists only in
simulated VC mode and deliberately bypasses session authentication and CSRF; it
represents the external wallet, not a signed-in portal user.

Swagger UI shares the backend's cookies when opened on the backend origin. Browsers
manage the session cookie; the CSRF header must use the current `XSRF-TOKEN` value.
Use the supplied frontend or a cookie-preserving HTTP client for wallet workflows.
The existing frontend API helper handles CSRF for portal requests.

## Response contract

Successful JSON response schemas and statuses are listed on each operation.
Creation endpoints use `201` where the controller creates a new resource. `204`
responses have no JSON body and should not be passed to `response.json()`.

Sign-in result polling returns `202 {"status":"PENDING"}` while waiting and `200`
with `SignInResultResponse` after successful authentication. A final credential
refusal returns `401`. Proof, check-in, credential issuance and renewal APIs also
have workflow states in their response bodies. A successfully retrieved `PENDING`,
`REFUSED`, `EXPIRED`, `FAILED` or `UNAVAILABLE` outcome can intentionally use `200`;
it does not mean the credential was accepted or issued. Check the documented body
status before presenting success.

A temporary sign-in provider outage returns `503` with `Retry-After`, retaining
the browser's pending request so it can retry the same request ID.

Membership, voting-proof and check-in starts share verifier admission control.
Local capacity or provider `SESSION_CAPACITY` returns `429`; shared provider
backoff returns `503`. Admission responses include `Retry-After` in seconds.
Admission Redis null results, connection failures and timeouts return `503` with
`Retry-After: 2`; an unconfirmed reservation cannot allocate a provider session.
Temporary result failures return workflow `UNAVAILABLE`: retry the same request
with backoff, without allocating a new session. A missing/expired provider session,
including after provider restart, returns `EXPIRED / PROVIDER_SESSION_LOST` and
requires an explicit fresh check. It creates no attendance or voting permission.
Retention never extends evidence validity. See [the runtime contract](membership-runtime.md#session-capacity-expiry-and-recovery).

HTTP errors use `application/json` and the common `ApiError` shape:

```json
{
  "status": 400,
  "code": "BAD_REQUEST",
  "message": "Bad Request",
  "requestId": "2bbac6d2-64b7-41c0-a093-993c2c517925"
}
```

`status` matches the HTTP status. Use `code` for client decisions; do not parse the
message. Every response includes the server-generated `X-Request-Id` header, which
matches an error's `requestId`. Client-supplied correlation IDs are not trusted.
Errors do not echo rejected values, credential tokens, provider payloads or internal
exception messages. Validation failures may use the generic `BAD_REQUEST` code;
the request schema describes required fields and limits.

| HTTP status | Meaning |
| --- | --- |
| `400` | Malformed/missing JSON, missing required fields, invalid UUID/enum/date/number or validation bounds. |
| `401` | Authentication required, expired session, suspended account or refused sign-in credential. |
| `403` | Insufficient permission, wrong society scope, ineligible membership or missing/invalid CSRF. |
| `404` | Resource is missing, not visible to the caller, or a simulated route is disabled. |
| `405` | HTTP method is not supported at that path; inspect `Allow`. |
| `406` | The endpoint cannot produce a representation accepted by the request. |
| `409` | Duplicate request, already-decided application, capacity limit or incompatible workflow state. |
| `415` | Unsupported request Content-Type; JSON bodies normally require `application/json`. |
| `422` | A documented business restriction, such as attempting to revoke your own membership. |
| `428` | Ballot casting requires a valid wallet membership proof first. |
| `429` | Request rate, proof-allocation cooldown or verifier session capacity limit. |
| `503` | Required integration is unavailable/unconfigured or sign-in capacity is exhausted. |
| `500` | Unexpected server failure; report the request ID. |

Security checks may reject a request before payload validation. For example, a POST
without a CSRF token can return `403` even if its JSON is malformed. Authentication
and role restrictions remain enforced by the security filters and services.

Readiness is the deliberate error-body exception: `GET /internal/ready` returns
`200 {"status":"ready"}` or `503 {"status":"starting"}`. It never exposes database
or Redis connection details. Sign-in and shared membership-provider admission
errors include `Retry-After` in seconds; unrelated `429`/`503` responses may omit it.

## Endpoint groups

OpenAPI contains the full methods, schemas and per-operation responses, including
the conditional simulated wallet. Roles apply to the caller; EXECUTIVE permission
is scoped to the selected society and ADMIN is a separate global role.

| Group | Main backend paths | Access and behavior |
| --- | --- | --- |
| Authentication | `/auth/*` | Wallet sign-in, current session, CSRF and logout. |
| Profile | `/me/display-name`, `/me/data` | Update the signed-in user's display name; see what the portal stores about them. |
| Society directory | `/societies`, `/societies/{societyId}` | Signed-in browsing of approved societies. Directory visibility does not mean anonymous access. |
| Society requests | `/societies/requests`, `/societies/requests/mine` | Request a society and inspect the caller's own requests. |
| Society administration | `/admin/societies/*` | Admin review, suspension and reactivation. |
| Executive profiles | `/executive/societies/*` | Discover the caller's societies and edit an approved society's profile. |
| Membership applications | `/societies/{societyId}/applications`, `/me/applications`, `/me/memberships` | Students apply; the society's executives review applications and manage members. |
| Executive roles | `/societies/{societyId}/executives` | Society executives list roles; presidents assign/remove them. |
| Events | `/societies/{societyId}/events/*` | Event management, registration, executive check-in and attendance. Listing includes approved and suspended societies under existing visibility rules. |
| Attendance exports | `/societies/{societyId}/events/{eventId}/attendance/export`, `/attendance/export.xlsx` | Executives export verified attendance after the event ends. The second suffix is relative to the same event path. |
| Voting | `/societies/{societyId}/votes/*` | Executive setup, member proof and ballots. Results are available only after the vote closes, including for executives. |
| Membership credentials | `/me/membership-credentials/*` | Owner-only offers/status; wallet binding and provider configuration are checked. |
| Membership proof and renewal | `/societies/{societyId}/membership-proofs/*`, `/societies/{societyId}/renewals/*` | Membership verification, renewal policies, requests and review. Exact paths are in OpenAPI. |
| Credential checks | `/admin/credential-checks`, `/executive/societies/{societyId}/credential-checks` | Admin-wide or society-scoped outcome log queries. |
| Readiness | `/internal/ready` | Anonymous startup and dependency readiness. |

## Request boundaries and downloads

Society browsing accepts `page >= 0` and `1 <= size <= 50`, defaulting to page `0`
and size `12`. Credential logs accept `page >= 0` and `1 <= size <= 200`, defaulting
to page `0` and size `50`. Omitted or empty paging parameters use these defaults;
nonnumeric, overflowing or out-of-range values return `400`.

Credential log `from` is inclusive and `to` is exclusive. Both are offset-bearing
ISO timestamps; when both are provided, `from` must be earlier than `to`.
UUID paths and enum values must match the generated schemas. Event and vote windows
must end at least one microsecond after they start, matching PostgreSQL timestamp precision. API timestamps represent
instants; the frontend formats calendar dates in `Australia/Sydney`.

The `.xlsx` attendance operation returns binary
`application/vnd.openxmlformats-officedocument.spreadsheetml.sheet`, with an
attachment `Content-Disposition` and `Cache-Control: no-store`. Read it as a file
or blob, not JSON. Errors from the same operation use the common JSON error body.

## Verification

Run `bash scripts/docker-tests.sh` for the isolated PostgreSQL/Redis backend check.
Controller regressions cover invalid payloads and parameters, security denials,
safe error bodies and HTTP negotiation headers. OpenAPI regressions check every
production controller mapping, real success/error variants, security declarations,
empty responses, readiness and binary downloads. No application database is reset
by this verification command.
