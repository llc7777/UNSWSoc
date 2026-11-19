# Portal data retention and deletion (H18CBANANA-71)

Status: **draft for team agreement.** Two parts are implemented (section 4). The client's answers (Minghao Cai, relayed by Agam) are quoted below.
Nothing in this file claims a policy was approved by the team or the client.
Provider-side session retention is a separate question (#66).

## 1. What the client said

| Topic | Client answer |
|---|---|
| Ended memberships | Revoke the credential, keep a short record for about 12 months, then keep only counts. A returning student starts a new membership. |
| Named check-ins | Keep for "months", to cover grants and disputes, then keep only per-event totals. No number was given. |
| Credential check log | Should not have personal details in it. |
| Votes | Results may be kept. The database must not be able to link ballots to voters. |
| Suspended societies | Freeze and keep everything. |
| Closed societies | Revoke any active credentials first, then treat every membership as ended on that date. |

## 2. Inventory

| Data | Where | Personal? | Who can read it | Purpose | Client answer applies | Today |
|---|---|---|---|---|---|---|
| Account: display name, email, student identifier, status | `users` | Yes (the identifier is opaque, V10) | The user; admins; executives see only "current member" | Sign-in, identity | Not covered | Kept forever |
| Role assignments | `role_assignments` | Yes (links user to society role) | Executives of that society, admins | Authorization | Not covered | Kept; removed when the role is removed |
| Memberships | `memberships` | Yes | The member; executives of the society | Eligibility, voting, check-in | Ended memberships | Kept forever, status goes `EXPIRED` or `REVOKED` |
| Applications | `membership_applications` | Yes | Applicant; society executives | Approval record | Not covered (ties to membership) | Kept forever |
| Issuance jobs, attempts, renewals | `membership_issuance_*`, `membership_renewals` | Indirect (reference a membership) | Service only | Credential issuance and renewal | Ends with the membership | Kept forever |
| Event registrations | `event_registrations` | Yes | Executives of the society | Event sign-up | Not covered | Kept forever |
| Attendance | `attendance_records` | Yes (named) | Executives, via the Arc export | Grants, disputes | Named check-ins | Kept forever |
| Verification results | `credential_verification_results` | Indirect (user, purpose, time) | Service only | Backs one attendance or ballot | Follows attendance and votes | Kept forever |
| Vote participation | `vote_participations` | Yes (who voted) | The voter only ("have I voted") | One vote per member | Votes | Kept forever |
| Ballots | `vote_ballots` | No direct identifiers | Counts per option | Results | Votes | Kept forever |
| Vote results and frozen eligible count | `votes` | No | Members and executives after close | Results | Votes: keep | Kept forever |
| Credential check log | `credential_check_log` | No user (V17 removed `user_id`). Society, event, time, reason code and request id remain | Admins; society executives for their society | Disputes and audit | No personal details | Append-only, kept forever |
| Society data | `societies`, `society_links` | No | Public once approved | Directory | Suspended and closed societies | Kept forever |
| Sessions | Redis | Yes | Service only | Signed-in state | Not covered | Idle timeout, 30 minutes by default |
| Proof, check-in and wallet state | Redis | Indirect | Service only | In-flight checks | Not covered | Short expiry, minutes |
| Application logs | Container logs | Must not contain raw credentials, tokens or student IDs | Operators | Operations | Not covered | Operator decision |
| Backups | Operator | Everything above | Operators | Recovery | Not covered | Not defined |

## 3. Where the client's answers do not match the system today

1. **Credential check log had `user_id`.** Fixed in V17 (D2). `request_id` is still stored, and server logs pair it with the user id, so the log is not yet fully anonymous. Tracked as a follow-up.
2. **The ballot to voter link is only application-level.** Participation and ballots are separate tables, but a reader with database access can still match them by `xmin` and physical row order (documented in the README, reproduced on PostgreSQL 18.6). The client's wording, "the database can't link ballots to voters", is stronger than what V7 achieves.
3. **No "closed society" status exists.** Society statuses are `PENDING`, `APPROVED`, `REJECTED` and `SUSPENDED`. Closing a society is a new lifecycle step.
4. **"Revoke the credential" needs provider revocation.** The portal can mark a membership revoked locally. Revoking the credential at the provider is #76 and is not built.
5. **"Months" is not a duration.** Named attendance cannot be expired until someone gives a number.
6. **Counts have no home.** There is no table that keeps per-society membership counts or per-event attendance totals once the named rows are gone.
7. **Deleting a membership has dependants.** Issuance jobs, attempts, renewals, applications and verification results reference it, and the vote eligible count is frozen on `votes` so it survives.

## 4. Behaviour

| Rule | Behaviour | Status |
|---|---|---|
| Ended membership | When a membership has been ended (expired, or revoked) for more than the retention period, count it per society and year in `ended_membership_counts`, then delete the membership with its issuance and renewal records. A later application creates a new membership. Suspended societies are skipped. Revoked memberships with no recorded revoke time are skipped, because when they ended is unknown. Applications and registrations are not removed. Off unless `RETENTION_ENDED_MEMBERSHIPS_ENABLED=true`; period `RETENTION_ENDED_MEMBERSHIPS_MONTHS`, default 12. | **Implemented** (`MembershipRetentionService`, V18) |
| Credential check log | No user is stored. V17 cleared the existing values and dropped the column. This one migration is the only authorised change to existing entries. Old row versions stay in storage until PostgreSQL vacuums the table, and in any earlier backup. | **Implemented** (V17) |
| Named attendance | After the retention period, write the per-event total, then clear the named rows. **No default period:** the job stays off until a number is set. | Future work (D1) |
| Ballots | Keep results. Rewrite a closed vote's ballots in one shuffled transaction so row order and `xmin` do not reflect who voted first. This narrows the link, it does not make it impossible. | Future work (D3) |
| Suspended society | No retention job touches it. | Implemented for the membership job |
| Closed society | Mark closed, revoke active credentials, end every membership on that date, then the ended-membership rule applies. | Future work (D4, needs #76) |
| Applications, registrations, role assignments | Not covered by the client's answer. Kept. | Open |

The membership job removes each batch and records its counts in one transaction, so a failure leaves both
unchanged, and a run can overlap another backend's run. It logs counts only. Tests cover removal and counting, the
cutoff, months configured, suspended and unknown-end memberships, issuance and renewal records, batches and re-runs,
a failure rolling back, and a student rejoining afterwards.

If !96 (membership history, V16) merges first, its terms are removed with the membership by its cascade. Eligible
counts for closed votes are saved on the vote, so they survive.

## 5. Decisions needed

| # | Question | Owner |
|---|---|---|
| D1 | How long are named check-ins kept? A number, in months. | Agam, with the client |
| D2 | Remove `user_id` from the credential check log? | **Decided: yes.** Client confirmed no personal details. Done in V17. The admin filter by user is gone (#34), and V17 is the one authorised exception to the append-only trigger. |
| D3 | Accept "narrowed, not eliminated" for ballots, or ask the client whether application-level separation is enough? | Agam, Nathan |
| D4 | Does "closed society" need a status and a button now, or is it documented as future work? | Team |
| D5 | Backups: how long are they kept, and what happens to deleted data in them? | Sangyeon (runtime) |
| D6 | What counts as "ended" for a membership: the end date or the revoke date? | **Decided: the end date for expired memberships, the revoke date for revoked ones.** Matches the client's 12 months after the credential ends. |

## 6. How a user or operator asks for deletion

Not implemented. Until a request process is agreed, deletion requests go to a society executive or admin, who has no delete action in the portal today.
