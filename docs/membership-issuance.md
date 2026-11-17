# Membership credential delivery (#12)

Dedicated issuer/verifier setup, starter provenance and current evidence gaps are
tracked in [Membership runtime](membership-runtime.md). Keep Education and
Membership origins, management credentials and runtime state separate.

Approval commits the active membership and its issuance job together. Wallet delivery runs separately, so a runtime outage never reverses approval. Both approved applications and approved society founders use the same delivery flow.

Open **Membership credentials** from the dashboard. The owner explicitly requests an offer, then opens it in the wallet used to sign in, or scans its QR. **Check status** asks the issuer for the exact issuance reference. An offer is not an issued credential. An issuer-confirmed credential still needs to be checked in the real wallet before accepting the story.

## Runtime setup still required

The team still needs to verify its CredWorks issuer/verifier setup and register an approved membership configuration. Real membership issuance therefore defaults to disabled. Do not mark #12 complete based on the simulator or mocked management responses.

The course operator now supplies team addresses and a private starter package, so buying a separate domain is no longer a prerequisite. Follow the current [team setup guide](https://credworks.xyz/developers): extract the complete starter, keep its tunnel credential private, start Docker, and run `./setup` from that folder. Windows setup uses a Docker-enabled WSL2 Linux terminal. Preserve the setup state and Docker volumes when retrying setup. The automated `TEAM_READY: Eligibility checked` result verifies synthetic student eligibility, not custom membership issuance or Android wallet receipt.

An operator must confirm the partner issuer runtime, its database and assigned HTTPS address, register a membership definition, obtain its signed issuer authorization and configure the runtime to use it. Use the upstream [partner setup](https://credworks.xyz/developers/partner-quickstart), [definitions](https://credworks.xyz/developers/partner-definitions) and [API](https://credworks.xyz/developers/partner-api). This adapter was checked against upstream commit `239edc2278835685da1c7bbae64a2cbd50885ed6`; compatibility with the supplied starter still requires live verification.

Proposed subject mapping, pending operator approval:

| Claim | Type | Source |
| --- | --- | --- |
| `membership_id` | string | Approved membership UUID |
| `society_id` | string | That membership's society UUID |
| `member` | boolean | Literal `true`, only after current eligibility checks |

The definition should require those three claims, cover the full membership term
and define a selective disclosure profile suitable for #20. The current registry
bounds its maximum validity at 31,536,000 seconds (365 days). Resolve any longer
term, including a 366-day calendar year, with the operator before enabling
issuance. Choose a definition ID under the actual registered issuer namespace,
an immutable version and credential type. Do not register placeholder origins or
assume the example is already authorized. No zID, name or email is sent in the
membership credential.

In a protected local `.env` file, configure Education sign-in with `VC_MODE=credworks`,
`VC_MANAGEMENT_URL`, `VC_MANAGEMENT_TOKEN` and its Education trust pins. Membership
issuance requires its own management connection. After operator approval, set:

```dotenv
MEMBERSHIP_ISSUANCE_ENABLED=true
MEMBERSHIP_ISSUANCE_MANAGEMENT_URL=<private issuer management base URL>
MEMBERSHIP_ISSUANCE_MANAGEMENT_TOKEN=<protected issuer management token>
MEMBERSHIP_CONFIGURATION_ID=<exact registered runtime configuration ID>
MEMBERSHIP_ISSUER_ORIGIN=https://<actual issuer hostname>
```

Both Docker startup modes pass these settings through. Issuance never falls back
to Education's management credentials. H18CBANANA-74 requires Membership runtime
origins, state and tokens separate from Education. The public issuer origin may differ from
the private management URL. Membership proof has separate verifier settings in
the [proof guide](membership-proof.md#modes-and-operator-configuration).

Keep the runtime management API on a private network reachable by the backend. Never paste its bearer token into Jira, chat, source control or an MR. Keep issuer state and the application PostgreSQL database persistent and backed up.

## Holder authorization and privacy

The authenticated Education result already carries a cryptographically verified holder JWK thumbprint. The server binds it to the same account in the rotated, Redis-backed login session. Issuance accepts no browser-supplied recipient key, claims or configuration ID. Signing out invalidates that session grant. An older session without the grant must sign in again. A different wallet cannot retrieve another wallet's handoff.

`GET /me/membership-credentials` returns only the owner's local state and current eligibility. It excludes capabilities, credential references and key fingerprints. The owner-only `POST /{jobId}/offer` and `POST /{jobId}/refresh` under that path may return the live wallet handoff, only to its bound session while the membership remains eligible. All responses use `Cache-Control: no-store`; every POST requires CSRF. IDs guessed by another account receive 404.

The handoff is a confidential bearer capability stored in the protected application database. Do not log it or include it in analytics. Entity and API status string representations exclude capabilities and holder keys. No credential bytes are stored by this application.

## Dispatch and recovery

Each attempt records its operation ID, configuration, recipient, deadline and sequence number in PostgreSQL before the provider POST. Its job retains the immutable approved membership and validity interval. Job row locking serializes competing clicks. Dispatch locks the account, society and membership rows and rechecks the current approval and term before the bounded provider call. It does not cache authorization in Redis.

States are `SENDING`, `OFFERED`, `ISSUED`, `EXPIRED`, `FAILED` and `UNCERTAIN`. `WAITING_FOR_HOLDER` means no attempt exists. Provider POSTs are never automatically retried. A missing or malformed response may follow a successful upstream write, so it becomes `UNCERTAIN`. A process crash leaves `SENDING`; an explicit status refresh after 60 seconds classifies that stranded attempt as uncertain. Neither state permits another offer. A committed offer reference can be polled repeatedly after an application restart.

The operator's update allowing presentation-result retrieval to be retried with the same session credentials does not establish idempotency for membership issuance POSTs. Keep issuance recovery conservative until the issuer's contract explicitly supports retrying the same operation.

For an uncertain attempt, an operator must inspect the exact application attempt and runtime ledger, preserve both databases, and correlate the existing issuance before deciding how to recover it. Do not reset an attempt or delete runtime state to retry. This change intentionally provides no button to override ambiguity.

CredWorks returns 409 `ISSUER_ISSUANCE_NOT_ISSUED` for offered, redeemed or failed protocol state. A token redeemed just before offer expiry can remain live for another 300 seconds in the pinned runtime. Real offers therefore become retryable only after that window and a new positive not-issued response. An outage or unknown issuance never counts as confirmed expiry. Verify this bound again when upgrading the runtime. Simulation uses its own explicit terminal expiry.

Issuance is not ongoing access authorization. #20 must verify the credential and current membership policy; revocation and renewal belong to their lifecycle stories. An already delivered capability cannot be cancelled by this application's local eligibility check alone.

## Renewal integration

Each attempt freezes the effective credential reference, exact source membership term and second-precision issued validity interval before dispatch. Dispatch refreshes the locked membership and cancels an attempt whose reference or term changed; it never rebuilds issued claims from a later membership state.

`MembershipInitialIssuanceService.find(membership)` resolves one persisted, provider-confirmed real issuance for that exact current reference and term. Pending, uncertain and simulated attempts cannot seed real renewal, and a receipt from an earlier term cannot link a rejoined membership. The renewal integration must resolve and persist this link while holding its existing membership lock. It must retain renewal's rotating `getEffectiveCredentialReference()` implementation when combining the two branches. The standalone issuance implementation uses the stable membership ID before renewal introduces rotations.

The lookup returns internal provider metadata only. It adds no public endpoint and does not accept an issuance ID from the browser or wallet. Provider confirmation does not establish physical wallet compatibility or receipt visibility.

## Real acceptance checklist

1. Complete the private team starter setup, then register and approve the definition and configuration above. Record the non-secret configuration ID and protected config file path in Jira.
2. Sign in with the supported Android wallet and approve that user's membership. Confirm one durable job exists.
3. Request the offer and receive the credential on the Galaxy Tab S8 if compatible, otherwise on a supported Android device. Verify the correct membership, society, holder and validity interval in the wallet.
4. Check the exact runtime issuance status, including receipt visibility in the wallet. Repeat polling and the offer request without creating duplicates.
5. Test a different account/wallet, expired offer, runtime outage and application restart. Confirm approval survives and ambiguous attempts cannot be blindly retried.

`POST /{jobId}/simulate-receipt` is authenticated, owner-only and only available with the simulated issuer. It is a test control and never proves real wallet receipt. #12 remains In Progress until the real acceptance checklist passes.
