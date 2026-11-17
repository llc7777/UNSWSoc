# H18CBANANA-77 integrated credential and authorization failure record

Base: `origin/dev` at `1d841ae`. Owner: Nathan Lai. Reviewer: Alfonso Kim (not yet reviewed).

This extends #36. #36 proves each service refuses a failed credential with the wallet mocked. This record covers the
same failures through the real HTTP API, with committed PostgreSQL rows, real Redis sessions and proof state, and the
browser's CSRF cookie.

**Everything here is simulated.** The wallet is the portal's simulated wallet, not CredWorks or a physical wallet.
A pass shows the portal's own refusals work. It does not show CredWorks or the Android wallet behave the same way.
No physical-wallet result is claimed.

## What was run

| Command | Result |
|---|---|
| `./gradlew test --tests '*VotingIntegrationTests'` in the `compose.test.yaml` backend container (PostgreSQL 18, Redis 8) | PASS: 21 test invocations |

Check-in already had this coverage in `EventCheckInIntegrationTests` (committed rows, Redis, CSRF, concurrent
presentations). Voting had only service-level tests, so `VotingIntegrationTests` was added to match it.

## Cases

| Case | Check-in (existing test) | Voting (`VotingIntegrationTests`) | Expected | Result |
|---|---|---|---|---|
| Expired credential | `unsuccessfulCredentialEvidenceNeverCreatesAttendanceOrVerification` | `unsuccessfulCredentialEvidenceNeverAllowsABallot` | Refused, no attendance or ballot | PASS |
| Revoked credential | same | same | Refused | PASS |
| Wrong society | `aCredentialForAnotherSocietyDoesNotAdmitItsHolder` | same test, `WRONG_SOCIETY` | Refused | PASS |
| Untrusted issuer, tampered | `CredWorksMembershipProofClientTest`, `EventCheckInCredentialFailureTest` (#36, provider mocked) | `INVALID` outcome | Refused | PASS (simulated only) |
| Holder mismatch | not applicable: the executive presents the member's own credential | `anotherMembersCredentialIsRefusedForThisVoter` | Refused as `NOT_VOTERS_MEMBERSHIP` | PASS |
| Local status overrides a valid credential | `aValidPresentationCannotOverrideTheLocalMembershipStatus` | `aValidPresentationCannotOverrideTheLocalMembershipStatus` | Refused (403 `MEMBERSHIP_REVOKED` or `MEMBERSHIP_EXPIRED`) | PASS |
| Revoked or expired after a good proof | `providerSuccessIsRecheckedAgainstChangesCommittedDuringTheCall` (`MEMBERSHIP_REVOKED`) | `aProofVerifiedBeforeTheMembershipEndedCannotCastABallot` | Ballot refused | PASS |
| Event or vote cancelled or closed | `anEventThatIsNotPublishedCannotStartCheckIn`, `providerSuccessIsRechecked...` (`EVENT_CANCELLED`) | `aProofVerifiedBeforeTheVoteEndedCannotCastABallot` | Refused, no new proof | PASS |
| Society suspended after a good proof | no integrated check-in test (gap, see below) | `aProofVerifiedBeforeTheSocietyWasSuspendedCannotCastABallot` | Refused | PASS |
| Replay | `replayAndAnotherPresentationKeepTheOriginalTime...` | `theSameProofCannotVoteTwice` | One attendance or ballot | PASS |
| Duplicate, simultaneous | `simultaneousPresentationsFromIndependentExecutiveSessions...` | `simultaneousBallotsFromOneMemberCreateOneBallot` (3 parallel casts: one 201, the rest 409 or 428) | One outcome | PASS |
| Provider outage | `SERVICE_UNAVAILABLE` case | `aProviderOutageIsRetryable...` | `UNAVAILABLE`, retryable, nothing recorded, other members unaffected | PASS |
| Response lost | replay test | `aLostAnswerDoesNotLoseTheProofOrAllowASecondBallot` | Proof still usable once, second ballot refused | PASS (see finding) |
| Another user's request | `anotherExecutiveCannotPollOrAnswerTheInitiatorsRequest` | `anotherMemberCannotPollOrAnswerMyProofRequest` | 404, no ballot | PASS |
| Role and sign-in | `signedOutStudentAndAnotherSocietysExecutiveCannotUse...` | `ballotsNeedASignedInMemberOfThisSociety` | 401 signed out, 403 non-member or other society's member | PASS |
| CSRF | `everyPostRequiresTheCurrentCsrfCookieAndHeader` | same name | 403 without the token | PASS |

## Finding

Polling a voting proof request again after it verified reads the same wallet answer and records another
`VOTING_ELIGIBILITY` verification row. The Redis proof is a single key that the second poll overwrites, so only one
ballot can still be cast: the vote-integrity rules hold. The cost is an unused verification row per repeat poll
inside the request's two-minute life. Check-in avoids this by claiming a request once. Changing voting to do the same
would turn a lost-answer retry into `CHECK_EXPIRED` in the browser, so it was left as is and is recorded here for
the team to decide.

## Not covered, and why

- **Suspended society at check-in.** `EventCheckInIntegrationTests` has no case for it. Voting does.

- **Physical wallet and real CredWorks.** Needs the approved issuer and verifier configuration and the Android wallet.
  Until that is run, expired, revoked, wrong-society and untrusted-issuer results from the real provider are unverified.
- **Provider-side revocation.** Tracked in #76.
- **Real response loss.** The simulated wallet answers inside the request, so a dropped connection to CredWorks
  itself was not exercised. The portal-side effect (a lost client response) was.
