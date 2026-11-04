# Membership renewal (H18CBANANA-29)

A current member opens **Renew membership** from their memberships page. The
default renewal window is the final 30 days before expiry, including the first
instant of that window and excluding expiry itself. Societies can disable renewal,
change the window, or require executive approval in their society settings. Approval
is required by default. A membership without an expiry date has no renewal window.

An approval-required request appears in the society's **Renewals** tab. Approval
authorizes the wallet step; it does not extend the membership. Where approval is
disabled, the request proceeds directly to that step. Neither path requires a new
membership application or another student eligibility presentation.

The new validity period starts when the immutable offer dispatch is prepared and
lasts 365 days (31,536,000 seconds). It must extend the existing expiry. This respects
the runtime's maximum credential lifetime; adding a year to the old expiry would
exceed that lifetime when renewing early. The policy does not promise an extra year
beyond the old expiry. The UI displays both dates before the member proceeds.

## Activation and old credentials

Until the provider confirms completion, the old expiry and credential reference
remain unchanged. Failures, cancellation, expired offers and unavailable providers
do not extend membership. A completed native renewal means that the wallet stored
the new credential and confirmed its receipt, and that the runtime retired the
predecessor. The portal independently verifies the old issuance is revoked and the
replacement issuance is active before committing the new expiry and reference.

The membership database ID stays stable. The new credential contains a fresh
`credentialSubject.membership_id` reference, with the same `society_id` and
`member: true`. Existing membership and voting proof checks resolve only the current
reference. They never fall back to the stable database ID after replacement. Cached
voting proofs also bind to that reference, so a proof collected before renewal cannot
back a ballot after activation. Ballot casting locks the membership until commit.

A renewal authorized and prepared before the previous expiry preserves `joinedAt`,
retaining continuous membership and existing voting eligibility even when the portal
observes wallet completion later. Its replacement validity overlaps the old term.
An expired member making a new application follows the separate rejoin workflow,
which resets `joinedAt`. A revoked membership cannot be renewed. Concurrent requests share one
open operation per membership, and source expiry/reference checks prevent a delayed
result from overwriting another membership change.

## Explicit local simulation

Set `MEMBERSHIP_RENEWAL_MODE=simulated` in the ignored `.env` file, rebuild/restart
the backend, and use the local test wallet. The independent `VC_MODE=simulated`
controls sign-in, and `MEMBERSHIP_PROOF_MODE=simulated` enables later proof checks.
These settings are not inferred from mock database seeding.

On a freshly seeded mock database, Alice (`z0000001`) has a Chess membership ending
14 days after seeding. Sign in as Alice, request renewal, then sign in as Emma
(`z0000003`) and approve it from the Chess Renewals queue. Return as Alice, prepare
the offer and use the explicitly labelled simulation controls. A successful
simulation activates a new expiry and reference; a failed simulation leaves the old
membership unchanged. Only the request owner can use these controls. They do not
exist in real mode. Simulator state is kept in the workspace's Redis namespace so
another backend instance can read the same operation.

Mock seeding preserves existing lifecycle decisions, including an issued renewal;
re-running the seeder does not move the expiry forward again. The documented mock
reset command resets the mock database, so use a fresh mock environment only when
intentionally starting another demonstration. Do not reset persistent data.

## Real CredWorks configuration and prerequisite

Real mode uses the native receipt-confirmed renewal extension at revision
`239edc2278835685da1c7bbae64a2cbd50885ed6`. It uses OpenID4VCI for successor issuance;
the initial HTTPS handoff is a holder-authorized renewal proposal, not a fabricated
credential offer URI. The wallet proves possession of the predecessor's holder key.
The portal does not ask the member to enter a key or provider issuance ID.

Configure these protected values from the authenticated operator:

| Setting | Value |
| --- | --- |
| `MEMBERSHIP_RENEWAL_MODE` | `credworks` |
| `MEMBERSHIP_RENEWAL_MANAGEMENT_URL` | Protected runtime origin; HTTPS except local loopback development |
| `MEMBERSHIP_RENEWAL_MANAGEMENT_TOKEN` | Private management bearer token |
| `MEMBERSHIP_RENEWAL_ISSUER_ORIGIN` | Exact HTTPS issuer origin used for handoff and credential URLs |
| `MEMBERSHIP_RENEWAL_CONFIGURATION_ID` | Registered generic membership issuer configuration |
| `MEMBERSHIP_RENEWAL_RUNTIME_REVISION` | The full pinned revision above |

The registered definition must accept the three membership claims and a 365-day
maximum validity. Use [the membership definition handoff](membership-runtime-handoff.md)
and the separate [proof configuration](membership-proof.md) for registration and
verification. Management tokens, private idempotency keys and provider metadata
never belong in browser settings, logs, commits or public MR descriptions.

**Initial issuance remains a prerequisite.** This branch's existing initial issuer
has no real issuance implementation. Legacy and seeded memberships therefore lack
a trusted provider issuance ID. Real renewal returns
`INITIAL_CREDENTIAL_NOT_LINKED` for these memberships. The trusted initial issuance
pipeline must persist its actual issuance ID through `Membership.linkInitialIssuance`
after verifying that the issued holder, society and membership claims match. Initial
issuance must use `getEffectiveCredentialReference()` for the membership claim;
the stable database ID can differ after rejoining or renewal. An
operator migration requires the same evidence. There is deliberately no member API
that accepts arbitrary provider IDs. This feature does not claim successful real
wallet acceptance for an unconfigured environment.

## Provider recovery and pinned contract

The backend saves an immutable dispatch before calling
`POST /management/issuer/renewals`: one private 43-character idempotency key,
predecessor ID, replacement claims, validity timestamps and offer expiry. Retrying
or polling repeats the exact authenticated request. A timeout can be recovered
without creating a second renewal. Changing mode or configuration cannot reinterpret
an existing dispatch as another provider operation. Database locks are held only for
short state changes, never during network calls.

The management renewal response does not expose the successor issuance ID. This
adapter deliberately pins the runtime's deterministic successor derivation
(`SHA-256/base64url(JSON.stringify(["credworks-renewal-successor-v1", renewal_id]))`,
first 22 characters), then verifies that exact issuance using authenticated management
status. This derivation is implementation-specific. A runtime upgrade requires a
contract review and adapter tests before changing the pin. Native `awaiting_receipt`
is pending even if the successor has already been issued; only confirmed completion
can rotate the local membership.

Contract sources: [native renewal API](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/docs/partner/api.md#post-managementissuerrenewals),
[receipt-confirmed renewal](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/docs/partner/operations.md#receipt-confirmed-renewal)
and [pinned issuer implementation](https://github.com/TDS-Digital-ID/credworks-integration/blob/239edc2278835685da1c7bbae64a2cbd50885ed6/apps/partner-runtime/src/issuer.ts).
