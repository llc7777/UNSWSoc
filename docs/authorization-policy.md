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
- Used today only by `SocietyProfileController`.

### Layer 4: service rules
Each service re-checks what it needs, inside the transaction. This is where the society lock is taken, so the
check and the change see the same state.

| Decision | Where it is made today | Exception on refusal |
|---|---|---|
| Executive of this society | `MembershipReviewService.requireExecutive` | `AccessDeniedException` (generic message) |
| Executive of this society | `VoteService.requireExecutive` | `NotSocietyExecutiveException` |
| Executive of this society | `SocietyProfileService.editableSociety` | `NotSocietyExecutiveException` |
| Executive of this society | `ExecutiveService.list` | `NotSocietyExecutiveException` |
| Executive, active user, approved society | `MembershipProofService.authorize` | `AccessDeniedException` (generic message) |
| President of this society | `ExecutiveService.requirePresident` | `NotSocietyPresidentException` |
| Current member or executive can see votes | `VoteService` | `NotSocietyMemberException` |
| Admin decides a society request | URL rule (`/admin/**`); no method-level check found | 403 from the security handler |

## What is deliberate defence in depth (keep)
- **Controller check plus service check** on society profile edits. The service comment says why: it checks the
  current assignment "even when the service is called outside its controller".
- **URL rule plus method rule** for executive endpoints: the URL rule is the fail-closed backstop, the method rule
  adds the society scope.
- **Re-checking after taking the society lock** in `MembershipReviewService`: the caller's role may have been
  removed while waiting, so the check before the lock is not enough.
- **Per-request role reload** in layer 1, even though the session already holds roles.

## Overlap that is accidental (candidates to share)
1. **"Is this user an executive of this society" is written six times** with the same repository call
   (`existsByUserIdAndRoleNameAndSocietyId(..., EXECUTIVE, ...)`), and refuses with two different exception types
   and three different messages. `AccessPolicy.isExecutiveOf` reads the caller from the `SecurityContext`, so
   services cannot reuse it with an explicit user id.
2. **"Is this membership current" exists twice**, as `VoteService.isCurrent` and `ExecutiveService.isCurrent`,
   with the same body (`statusAt(now) == ACTIVE` and the term has started). The rule belongs on `Membership`.
3. **"President" is a title string** (`ExecutiveService.PRESIDENT`, compared ignoring case) used by
   `ExecutiveService` and `SocietyService.makeFirstPresident`. The predicate for "is a president" and "is the last
   president" belongs next to the role assignment, not inside one service.

## Proposed consolidation (not done yet)
- Add explicit-user society predicates next to `AccessPolicy`, for example `isExecutiveOf(userId, societyId)` and
  `requireExecutiveOf(userId, societyId)` throwing `NotSocietyExecutiveException`, and make the services call
  them. `AccessPolicy.isExecutiveOf(societyId)` becomes a thin wrapper over the same predicate.
- Move the "current membership" rule to a method on `Membership` and delete the two copies.
- Move "is a president" and "last president" next to the role assignment and use them from `ExecutiveService`,
  `SocietyService` and the revoke rule.
- Keep every check listed under "deliberate defence in depth". The change replaces copies, not layers.
- Verify with the existing access tests (`RoleAccessTest`, `RoleRefreshFilterTest`, the controller and service
  access tests). Add a test only for a concrete gap.

## Coordination
The proposed changes touch `MembershipReviewService` and `ExecutiveService`, which the open revoke MR (!64) also
changes. Do the code consolidation after !64 merges, or rebase on it, to avoid conflicting edits.
