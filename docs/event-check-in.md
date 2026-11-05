# Credential event check-in (H18CBANANA-23)

An executive opens **My society > Event check-in**, chooses an event, and opens
check-in mode. Each attendee scans a fresh presentation request with their wallet.
An admitted attendee appears in the attendance list with the server's check-in
time. The next attendee gets a new request; an earlier attendee's proof is never
permission to admit someone else.

## Eligibility and results

This story uses the eligibility supported by the current event model: a current
membership of the event's society. It does not introduce a registration requirement,
ticket types or additional eligibility rules. The executive must be a current,
active executive of that society, and the society must be approved. Check-in is
available only when the event is PUBLISHED and its start time has been reached
without reaching its end time. Every decision uses the backend's shared Clock.

The wallet discloses only `membership_id`, `society_id` and boolean `member`.
The verifier checks the credential, holder binding, trust pins, validity and
status. The application also checks the current local membership, holder account,
society and event before recording attendance. A browser-supplied attendee ID is
never accepted as real credential evidence.

After membership renewal, `membership_id` is the current credential reference,
which can differ from the membership database ID. Both the holder lookup and the
locked membership lookup resolve that effective reference. Retired references are
refused; presenting a replacement credential after an earlier successful check-in
still returns the original attendance record and time.

- `ADMITTED`: one attendance record and one minimal EVENT_CHECK_IN / VALID
  verification outcome are committed together.
- `ALREADY_CHECKED_IN`: the original check-in time is returned; no duplicate
  attendance or verification record is written.
- `REFUSED`: the credential or current eligibility was refused. The screen shows
  the reason, and no attendance is written.
- `PENDING`: the wallet has not returned a decision.
- `EXPIRED`: the presentation request ended; start a new request.
- `UNAVAILABLE`: verification could not complete. Retry the existing request;
  an outage never admits an attendee.

The provider's `FRESHNESS_CHECK_FAILED` and `STATUS_CHECK_FAILED` reasons identify
failed validity/freshness and credential status checks. They do not prove whether
an individual credential expired or was revoked. Local membership and event
eligibility failures have their own reason codes.

## Configuration and demonstration

Check-in uses the existing generic membership verifier and `MEMBERSHIP_PROOF_*`
settings documented in [Membership proof](membership-proof.md). The default mode
is `disabled`; there is no automatic fallback from real verification to simulation.
No schema migration or new external service is required by this feature.

For a local demonstration:

1. Set `MEMBERSHIP_PROOF_MODE=simulated` in the private `.env` and start the mock
   stack with `bash scripts/docker-mock.sh`.
2. Sign in as Emma (`z0000003`), open **My society > Event check-in**, and choose
   **Chess Check-in Demo**. This explicitly labelled mock event runs from January
   2026 through the end of the 2030 Sydney membership year. It starts with no
   attendance records. Repeated seeding preserves its saved state and attendance.
3. Start check-in mode and submit a VALID simulated proof for Alice. Confirm that
   the screen admits her and lists her check-in time.
4. Start a fresh request for Alice. Confirm ALREADY_CHECKED_IN with the same time
   and a single attendance row.
5. Start new requests using expired, revoked, invalid and wrong-society outcomes.
   Confirm refusal reasons and that attendance does not grow.

Simulation uses selected local test members and displays a TEST MODE banner. Its
QR is a test request, not a real wallet presentation. For a real wallet, configure
`MEMBERSHIP_PROOF_MODE=credworks` and the approved issuer, verifier, definition,
profile and key pins. The real QR contains the verifier's OpenID4VP activation URI.

## API

All paths below require an authenticated, authorized society executive. Mutating
requests require the existing CSRF token. Responses are not cacheable.

Base path: `/societies/{societyId}/events`.

| Method and suffix | Purpose |
| --- | --- |
| `GET /check-in` | Events with their server-calculated `running` flag. |
| `GET /{eventId}/attendance` | Recorded attendance: `attendanceId`, `displayName`, `checkedInAt`. |
| `POST /{eventId}/check-ins` | Start or resume a request: `requestId`, `walletUri`, `requestedClaims`, `expiresAt`, `simulated`. |
| `POST /{eventId}/check-ins/{requestId}/result` | Read the decision for that executive and event. |
| `POST /{eventId}/check-ins/{requestId}/simulate` | Explicit test mode only: `{ "membershipId": "uuid", "outcome": "VALID" }`. |

Decision fields are `requestId`, `status`, `reasonCode`, `simulated`, `checkedInAt`
and `attendeeName`. Check-in time and attendee name are present for an admission
or an already recorded attendance. Names come from the local account, not wallet
claims. Raw credentials, presentations, holder keys and provider payloads are not
stored in the attendance or verification tables.

Requests are bound to the executive, event and verifier configuration in a
dedicated Redis namespace. Expired, superseded or other-event requests cannot
admit anyone. Database locking and the existing UNIQUE(event_id, user_id)
constraint protect against two doors checking in the same attendee concurrently.

## Verification and remaining wallet acceptance

Backend tests cover current eligibility, expiry/refusal reasons, duplicate and
concurrent attendance, request isolation, authorization and CSRF. Frontend tests
cover the QR, admission/refusal/duplicate feedback and refreshed attendance.

With the private verifier and a real wallet, still verify the QR scan and
presentation, a valid admission, expired/revoked/wrong-society refusal, an already
checked-in attendee, and retry after a lost provider response. Record the runtime
revision and outcomes without copying wallet payloads or private capabilities
into tickets or logs. Automated simulation alone does not complete real-wallet
acceptance.
