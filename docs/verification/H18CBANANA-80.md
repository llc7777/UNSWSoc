# H18CBANANA-80: Requirement-to-test matrix (administration, executive roles, voting)

Owner: Agam Singh. Reviewer: Nathan Lai.

Baseline: `dev` at `e5fba04`, pipeline #3278852 (14 Nov 2026), green. "Pass" below means the listed tests ran and passed in that pipeline. Rows marked **Open** still need evidence before #80 can move to Done.

Test locations: backend tests are under `backend/src/test/java/com/unswsoc/backend/` (class#method). Frontend tests are Vitest files in `frontend/__tests__/`.

## 1. Society administration

| ID | Requirement | Ticket | Covered by | Result |
|---|---|---|---|---|
| A1 | A student can request a new society; an admin sees pending requests | #7 | `SocietyReviewTests#adminSeesPendingRequests`; `request-society.test.tsx` | Pass |
| A2 | An admin approves a request and the society becomes active | #8 | `SocietyReviewTests#approveMarksSocietyApproved`; `society-review.test.tsx` | Pass |
| A3 | Rejection needs a reason, stored trimmed, and grants no role | #8 | `SocietyReviewTests#rejectStoresTrimmedReason`, `#rejectionGivesTheRequesterNoRole` | Pass |
| A4 | Only admins can review requests; a request can't be decided twice | #8 | `SocietyReviewTests#nonAdminIsRefused`, `#cannotReviewTwice`, `#unknownSocietyIsNotFound` | Pass |
| A5 | Two admins deciding at once: exactly one decision commits | #58 | `SocietyReviewConcurrencyTests#secondAdminWaitsForTheFirstAndThenSeesItDecided`, `#concurrentApprovalsCreateOnlyOneFounderJob`, `#rollbackRemovesApprovalMembershipRoleAndJobTogether` | Pass |
| A6 | Approval makes the requester President and an active member | #65 | `SocietyReviewTests#approvalMakesTheRequesterItsPresidentAndAnActiveMember` | Pass |
| A7 | An admin can suspend an approved society with a reason; it leaves the directory, memberships kept | #33 | `SocietySuspensionTests#suspendedSocietyLeavesTheDirectoryButKeepsItsMemberships`, `#onlyAnApprovedSocietyCanBeSuspended`; `society-suspensions.test.tsx` | Pass |
| A8 | Executives see why their society was suspended | #33 | `SocietySuspensionTests#executivesSeeWhyTheirSocietyWasSuspended`; `applications-review.test.tsx`, `my-societies.test.tsx` | Pass |
| A9 | Reactivation restores the society and clears the reason | #33 | `SocietySuspensionTests#reactivatingRestoresTheSocietyAndClearsTheReason`, `#onlyASuspendedSocietyCanBeReactivated` | Pass |
| A10 | Only admins can suspend, reactivate or list societies to manage | #33 | `SocietySuspensionTests#onlyAdminsCanSuspendOrReactivate`, `#adminsManageApprovedAndSuspendedSocietiesButNotRequests`; `RoleAccessTest#theRealSocietyAdminEndpointsAreClosedToStudentsAndOpenToAdmins` | Pass |
| A11 | The database refuses an inconsistent suspension record | #33 | `SocietySuspensionTests#databaseRefusesAReasonOnASocietyThatIsNotSuspended`, `#databaseRefusesAReasonWithoutWhenItHappened` | Pass |

## 2. President and executive roles

| ID | Requirement | Ticket | Covered by | Result |
|---|---|---|---|---|
| E1 | The president can make a current member an executive | #31 | `ExecutiveServiceTests#presidentMakesActiveMemberAnExecutive`; `executives-panel.test.tsx` | Pass |
| E2 | Only the president assigns roles | #31 | `ExecutiveServiceTests#otherExecutivesCannotAssignRoles` | Pass |
| E3 | Only a currently valid member can become an executive (not expired, not yet started, not another society's) | #31, #68 | `ExecutiveServiceTests#onlyActiveMembersCanBecomeExecutives`, `#expiredMemberCannotBecomeAnExecutive`, `#memberWhoseTermHasNotStartedCannotBecomeAnExecutive`, `#membershipFromAnotherSocietyIsNotFound` | Pass |
| E4 | A member holds at most one executive role per society | #31 | `ExecutiveServiceTests#memberCannotHoldTwoExecutiveRoles` | Pass |
| E5 | Removing an executive ends the role; the last president can't be removed | #31 | `ExecutiveServiceTests#removedExecutiveLosesTheRole`, `#lastPresidentCannotBeRemoved`, `#unknownExecutiveRoleIsNotFound` | Pass |
| E6 | Handover: a president can step down once a new one is assigned | #31 | `ExecutiveServiceTests#presidentCanHandOverOnceANewPresidentIsAssigned` | Pass |
| E7 | Only executives see the executive list; responses build without an open transaction | #31, #68 | `ExecutiveServiceTests#onlyExecutivesSeeTheExecutiveList`; `ExecutiveResponseOutsideTransactionTests#listingReturnsNamesWithoutAnOpenTransaction`, `#assigningReturnsTheNewExecutiveWithoutAnOpenTransaction` | Pass |
| E8 | An executive is limited to their own society; a removed role stops working in the same session | #31 | `RoleAccessTest#executiveIsLimitedToTheirOwnSociety`, `#executiveOfAnotherSocietyIsToldWhyAndNothingRuns`, `#revokedRoleStopsWorkingInTheSameSession` | Pass |
| E9 | Revoking an executive's membership ends their authority over that society only; the last president and self-revocation are protected | #25 | `MembershipReviewTests#revokingAnExecutivesMembershipEndsTheirManagementAuthorityOverThatSocietyOnly`, `#aTreasurerCannotRevokeTheLastPresidentAndTheSocietyKeepsThem`, `#anExecutiveCannotRevokeTheirOwnMembershipAndKeepsTheirRole` | Pass |
| E10 | Two presidents revoking each other at once leave the society with one president | #25 | `MembershipReviewConcurrencyTests#twoPresidentsRevokingEachOtherAtOnceLeaveTheSocietyWithOnePresident` | Pass |

## 3. Voting

| ID | Requirement | Ticket | Covered by | Result |
|---|---|---|---|---|
| V1 | An executive creates a vote with options, a voting window and an eligibility cut-off | #26 | `VoteServiceTests#executiveCreatesOpenVoteWithOptionsInOrder`; `society-votes.test.tsx` | Pass |
| V2 | Students and other societies' executives can't create votes | #26 | `VoteServiceTests#studentCannotCreateVote`, `#executiveOfAnotherSocietyCannotCreateVote`, `#unknownSocietyIsNotFound` | Pass |
| V3 | Invalid windows and options are refused (closes before opening or in the past, cut-off after opening, duplicate options) | #26 | `VoteServiceTests#voteMustCloseAfterItOpens`, `#voteCannotCloseInThePast`, `#eligibilityCutoffCannotBeAfterOpening`, `#optionsMustBeDifferentIgnoringCase`, `#editKeepsTheSameRules` | Pass |
| V4 | A vote can be edited until the first ballot, then it's locked | #26 | `VoteServiceTests#executiveEditsVoteAndReplacesOptions`, `#voteIsLockedOnceSomeoneHasVoted`, `#studentCannotEditVote` | Pass |
| V5 | Only current members and executives see a society's votes | #26 | `VoteServiceTests#activeMemberSeesVotesWithBallotCounts`, `#nonMemberCannotSeeVotes`, `#revokedMemberCannotSeeVotes`, `#expiredMemberCannotSeeVotes`, `#memberWhoseTermHasNotStartedCannotSeeVotes` | Pass |
| V6 | A current member casts one ballot; a second is refused, including a double-click | #27 | `BallotServiceTests#currentMemberCastsABallot`, `#secondBallotIsRefused`; `BallotConcurrencyTests#doubleClickSavesOneBallotAndRefusesTheOther`; `BallotServiceUnitTests#duplicateBallotKeyMeansAlreadyVoted` | Pass |
| V7 | A ballot needs a wallet membership proof for this vote | #27 | `BallotServiceTests#ballotWithoutAWalletProofIsRefused`, `#proofForAnotherVoteCannotBeUsed`, `#requireEligibleRefusesBeforeAnyWalletStep` | Pass |
| V8 | Members who joined after the cut-off, or whose membership isn't current, are refused with their own reason | #27 | `BallotServiceTests#memberWhoJoinedAfterTheCutoffIsRefused`, `#eachMembershipProblemHasItsOwnReason` | Pass |
| V9 | Ballots are only accepted while the vote is open, checked after the lock is taken | #27 | `BallotServiceTests#voteThatIsNotOpenRefusesBallots`; `BallotServiceUnitTests#ballotWaitingForTheLockPastTheCloseIsRefused`, `#ballotChecksPostLockTimeWithoutReturningATimestamp` | Pass |
| V10 | A ballot can only choose an option from its own vote, in its own society | #27 | `BallotServiceTests#optionFromAnotherVoteIsRefused`, `#voteFromAnotherSocietyIsNotFound` | Pass |
| V11 | A suspended society accepts no ballots and no new or edited votes, even with a proof verified earlier | #33 | `BallotServiceUnitTests#aProofVerifiedBeforeTheSocietyWasSuspendedCannotCastABallot`, `#aSuspendedSocietyIsRefusedBeforeTheWalletIsAsked`; `SocietySuspensionTests#executivesCannotCreateOrEditVotesWhileSuspended` | Pass |
| V12 | Renewal invalidates an earlier proof but keeps continuous voting eligibility | #27, #29 | `BallotServiceTests#renewalInvalidatesAnAlreadyVerifiedProofAndPreservesContinuousVotingEligibility`; `BallotConcurrencyTests#ballotWaitingForRenewalCannotUseThePreviousCredentialsProof` | Pass |
| V13 | Results only after the vote closes, for members and executives alike, with counts per option | #28 | `VoteResultsTests#closedVoteShowsCountsPerOptionInOrder`, `#voteWhoseCloseTimeHasPassedCountsAsClosed`, `#memberMustWaitUntilTheVoteCloses`, `#executiveAlsoWaitsUntilTheVoteCloses` | Pass |
| V14 | Turnout is ballots out of eligible members, and the eligible count is frozen at close | #28, #70 | `VoteResultsTests#turnoutIsBallotsOutOfEligibleMembers`, `#eligibleCountStaysTheSameAfterMembershipsChange`, `#closedVotesGetTheirEligibleCountSaved`, `#savedCountIsWriteOnce`, `#reopeningAVoteClearsItsSavedCount` | Pass |
| V15 | Non-members, lapsed members and members whose term hasn't started can't read results | #28 | `VoteResultsTests#nonMemberAndLapsedMemberAreRefused`, `#memberWhoseTermHasNotStartedIsRefused`, `#draftVoteAndAnotherSocietysVoteAreNotFound` | Pass |

## 4. Open items

| ID | What's needed | Owner | Status |
|---|---|---|---|
| O1 | Agree #70 cut-off and close behaviour (historical eligibility across membership term changes) and confirm V8, V12 and V14 still hold after it merges | Agam, Saakshi, Sangyeon | Open |
| O2 | Live wallet run of V6–V9 with the Android wallet and the allocated Membership verifier (automated tests use the simulated wallet) | Alfonso (#81) | Open |
| O3 | Browser walk-through of A7–A9, E1–E6 and V1–V13 in the UI | Dylan (#75) | Open |
| O4 | Client decisions on retention of memberships, attendance, votes and closed societies | Agam (#79), Nathan (#71) | Asked 15 Nov, awaiting reply |

Outcomes and evidence from O1–O4 go into Dylan's evaluation section (#86).
