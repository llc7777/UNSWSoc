# Authorization policy boundaries (H18CBANANA-62)

This describes which layer owns each access decision today, which overlaps are deliberate defence in depth, and
which duplicated predicates should be shared. It is a maintainability map, not a claim that role enforcement is
broken. Suspension and immediate role removal behave as described under "Layer 1" and must not change.

## The layers and what each one owns

| Layer | Where | Owns |
|---|---|---|
| 1. Session and account | `RoleRefreshFilter` | Who the caller is, whether the account is still ACTIVE, and the caller's global roles |
| 2. URL rules | `SecurityConfig` (`authorizeHttpRequests`) | Signed in at all, plus the global role for `/admin/**` and `/executive/**` |
| 3. Method security | `AccessPolicy` via `@PreAuthorize` | "Executive of this society" on a controller method |
| 4. Service rules | the `*Service` classes | Society-scoped and domain rules, checked inside the transaction next to the data they protect |

### Layer 1: session and account (`RoleRefreshFilter`)
- Runs on every request, after the session's security context loads and before any authorization decision.
- Reloads the account status and the global roles (`STUDENT`, `EXECUTIVE`, `ADMIN`) from the database. Roles are
  never trusted from the session, so a role removed in the database stops working on the caller's next request.
- A suspended account has its session ended and is answered 401 `ACCOUNT_SUSPENDED` (`JsonAuthHandlers`).
- `RoleAuthorities` is the one place a `RoleName` becomes a Spring Security authority (`ROLE_<name>`).

### Layer 2: URL rules (`SecurityConfig`)
- Public: the sign-in start and result, the CSRF cookie endpoint and the readiness probe.
- `/admin/**` needs the global `ADMIN` role. `/executive/**` needs the global `EXECUTIVE` role. Everything else
  needs a signed-in user.
- This layer is global and fails closed: a new endpoint under those prefixes is protected even if nobody adds an
  annotation. It cannot say *which society* the caller runs.

### Layer 3: method security (`AccessPolicy`)
- `@access.requireExecutiveOf(#societyId)` checks the caller's current `EXECUTIVE` role assignment for that
  society and answers 403 `NotSocietyExecutiveException`.
- Used by `SocietyProfileController` and `CredentialCheckController`.
- `AccessPolicy` also has explicit-user overloads, `isExecutiveOf(userId, societyId)` and
  `requireExecutiveOf(userId, societyId)`, for services that already know the user. The caller-from-context
  versions delegate to them, so the check is written once. Implemented in this MR.

### Layer 4: service rules
Each service re-checks what it needs, inside the transaction. This is where the society lock is taken, so the
check and the change see the same state.

| Decision | Where it is made today | Exception on refusal |
|---|---|---|
| Executive of this society | `MembershipReviewService.requireExecutive`, using `access.isExecutiveOf(userId, societyId)` | `AccessDeniedException` (generic message, kept) |
| Executive of this society | `VoteService` (create, edit) via `access.requireExecutiveOf(userId, societyId)` (shared in this MR) | `NotSocietyExecutiveException` |
| Executive of this society | `SocietyProfileService.editableSociety` via `access.requireExecutiveOf(userId, societyId)` (shared in this MR) | `NotSocietyExecutiveException` |
| Executive of this society | `ExecutiveService.list` via `access.requireExecutiveOf(userId, societyId)` | `NotSocietyExecutiveException` |
| Executive, active user, approved society | `MembershipProofService.authorize`, executive part via `access.isExecutiveOf(userId, societyId)` | `AccessDeniedException` (generic message, kept) |
| President of this society | `ExecutiveService.requirePresident`, using `RoleAssignment.isPresident()` | `NotSocietyPresidentException` |
| Not the last President | `ExecutiveService.remove` and `MembershipReviewService.revoke`, using `RoleAssignmentRepository.isOnlyPresident` | `ExecutiveRoleConflictException`, `LastPresidentException` |
| Current member or executive can see votes | `VoteService.list` (executive via `access.isExecutiveOf`, member via `Membership.isCurrentAt`) | `NotSocietyMemberException` |
| Current member or executive can ask "have I voted" | `BallotService.mine` (member via `Membership.isCurrentAt`) | `BallotRefusedException(NOT_A_MEMBER)` |
| Current member may cast a ballot, with the reason it fails | `BallotService.whyNotCurrent` (built on `Membership.isCurrentAt`) | `BallotRefusedException` with a refusal code |
| Admin decides or lists society requests | URL rule (`/admin/**`) and a service re-check: `SocietyService.requireAdmin` (pending, approve, reject) and `SocietySuspensionService.requireAdmin` (suspension actions) | 403 from the security handler, or `AccessDeniedException` from the service |

## What is deliberate defence in depth (keep)
- **Controller check plus service check** on society profile edits. The service comment says why: it checks the
  current assignment "even when the service is called outside its controller".
- **URL rule plus method rule** for executive endpoints: the URL rule is the fail-closed backstop, the method rule
  adds the society scope.
- **Re-checking after taking the society lock** in `MembershipReviewService`: the caller's role may have been
  removed while waiting, so the check before the lock is not enough.
- **Per-request role reload** in layer 1, even though the session already holds roles.
- **URL rule plus service re-check** for admin actions. `AdminSocietyController` has no method annotation, so the
  service check is the second layer, and it must stay.

## Overlap that is accidental (candidates to share)
Status in this MR: items 1 to 3 are done. Item 4 is a candidate left for later.

1. **"Is this user an executive of this society" was written six times** with the same repository call
   (`existsByUserIdAndRoleNameAndSocietyId(..., EXECUTIVE, ...)`), refusing with two different exception types
   and three different messages. *Done here for `VoteService` and `SocietyProfileService`, which now use the
   explicit-user `AccessPolicy` predicate.* The remaining copies in `MembershipReviewService.requireExecutive`,
   `ExecutiveService.list` and `MembershipProofService.authorize` now use it too, after !64 merged. Each keeps its
   own exception and message, so what callers see is unchanged.
2. **"Is this membership current" was written twice**, as `VoteService.isCurrent` and `ExecutiveService.isCurrent`,
   with the same body (`statusAt(now) == ACTIVE` and the term has started). *Done here:* the rule is
   `Membership.isCurrentAt(now)`, `VoteService`, `ExecutiveService` and `BallotService` all use it, and
   `VoteService.isCurrent` is removed. `BallotService.whyNotCurrent` only works out the reason on top of it.
3. **"President" was a title string** (`ExecutiveService.PRESIDENT`, compared ignoring case) used by
   `ExecutiveService`, `SocietyService.makeFirstPresident` and the revoke rule. *Done here:* the title is
   `RoleAssignment.PRESIDENT_TITLE`, "is a president" is `RoleAssignment.isPresident()`, and "is the only
   president" is `RoleAssignmentRepository.isOnlyPresident`, used by both the executive removal and revoke rules.
4. **"Is this user a portal admin" is written twice**, as `SocietyService.requireAdmin` and
   `SocietySuspensionService.requireAdmin`, with the same repository call and different messages. Not changed in
   this MR; a later candidate for an `AccessPolicy` predicate.

## Consolidation
Implemented in this MR:
- Explicit-user society predicates next to `AccessPolicy` (`isExecutiveOf(userId, societyId)`,
  `requireExecutiveOf(userId, societyId)` throwing `NotSocietyExecutiveException`), used by `VoteService` and
  `SocietyProfileService`. `AccessPolicy.isExecutiveOf(societyId)` is a thin wrapper over the same predicate.
- The "current membership" rule on `Membership` (`isCurrentAt`), replacing the two copies.

Also implemented in this MR, after !64 merged:
- `MembershipReviewService`, `ExecutiveService.list` and `MembershipProofService` use the explicit-user
  `AccessPolicy` predicate. `MembershipReviewService` and `MembershipProofService` still throw
  `AccessDeniedException` with their original messages, so the response a caller sees does not change.
- "Is a president" and "only president" live next to the role assignment and are used by `ExecutiveService`,
  `SocietyService` and the revoke rule.

Every check listed under "deliberate defence in depth" is kept. The change replaces copies, not layers. It is
verified with the existing access tests; no new test was added because no concrete gap turned up.

## Coordination
The consolidation touches `MembershipReviewService` and `ExecutiveService`, which the revoke MR (!64) also changed.
!64 has merged, so this MR is built on it. Pending MRs that still call `VoteService.isCurrent` or
`ExecutiveService.isPresident` must switch to `Membership.isCurrentAt` and `RoleAssignment.isPresident` when they
sync with `dev`.
