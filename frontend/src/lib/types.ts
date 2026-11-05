// Each type mirrors a Java record in backend/.../dto
// When you add or change a backend DTO, update the matching type here in the same MR !!!

// Enums

export type SocietyStatus = "PENDING" | "APPROVED" | "REJECTED" | "SUSPENDED";

export type SocietyCategory =
  | "FACULTY"
  | "CULTURAL"
  | "FAITH"
  | "SPECIAL_INTEREST"
  | "SOCIAL_JUSTICE"
  | "SPORT";

export type ApplicationStatus = "PENDING" | "APPROVED" | "REJECTED";

export type MembershipStatus = "ACTIVE" | "EXPIRED" | "REVOKED";

export type RoleName = "STUDENT" | "EXECUTIVE" | "ADMIN";

// Shared

/** One page of results from a paginated endpoint. Pages start at 0. */
export type PageResponse<T> = {
  content: T[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
};

/** JSON body of an error response (401, 403 and other handled errors). */
export type ApiErrorBody = {
  status: number;
  code: string;
  message: string;
  requestId: string;
};

// Auth (H18CBANANA-4, 5)

/** GET /auth/me */
export type MeResponse = {
  userId: string;
  roles: RoleName[];
  // Added by the sessions story (H18CBANANA-6). A backend without it leaves them out.
  displayName?: string;
  // H18CBANANA-53: true while the account still has the sign-in placeholder name
  displayNameRequired?: boolean;
  sessionTimeoutSeconds?: number;
};

/** POST /auth/signin/start */
export type SignInStartResponse = {
  requestId: string;
  walletUri: string;
  expiresAt: string;
  requestedClaims: string[];
  simulated: boolean;
};

/** POST /auth/signin/result body */
export type SignInRequest = {
  requestId: string;
};

/**
 * POST /auth/signin/result once signed in (200). firstSignIn is true only for the
 * sign-in that created the account; studentId is the one claim the account stores;
 * verifiedAt is when this sign-in's verification was saved (ISO 8601).
 */
export type SignInResultResponse = MeResponse & {
  firstSignIn: boolean;
  studentId: string;
  verifiedAt: string;
};

/** POST /auth/signin/result while the wallet hasn't answered yet (202) */
export type SignInPending = {
  status: "PENDING";
};

// Society requests (H18CBANANA-7, 8)

/** POST /societies/requests body */
export type CreateSocietyRequest = {
  name: string;
  description: string;
};

/** POST /admin/societies/{id}/reject body */
export type RejectSocietyRequest = {
  reason: string;
};

/** Society requests and admin review responses */
export type SocietyResponse = {
  id: string;
  slug: string;
  name: string;
  description: string;
  status: SocietyStatus;
  rejectionReason: string | null;
  suspensionReason: string | null;
  createdAt: string;
};

// Society directory (H18CBANANA-9)

/** One card in GET /societies */
export type SocietySummaryResponse = {
  id: string;
  slug: string;
  name: string;
  description: string;
  category: SocietyCategory | null;
};

/** One executive on a society page: public title and display name only */
export type ExecutiveResponse = {
  title: string;
  displayName: string;
};

/** GET /societies/{id} */
export type SocietyDetailResponse = SocietySummaryResponse & {
  executives: ExecutiveResponse[];
  links: SocietyLink[];
};

export type SocietyLink = {
  label: string;
  url: string;
};

/** PUT /executive/societies/{id}/profile body */
export type UpdateSocietyProfileRequest = {
  description: string;
  category: SocietyCategory | null;
  links: SocietyLink[];
};

// Membership applications (H18CBANANA-10)

/** One item in GET /me/applications, and the 201 response from POST /societies/{id}/applications */
export type ApplicationResponse = {
  id: string;
  societyId: string;
  societyName: string;
  status: ApplicationStatus;
  appliedAt: string;
};

/** One item in GET /me/memberships: the signed-in student's membership, with its status as of now (H18CBANANA-52) */
export type MyMembershipResponse = {
  societyId: string;
  societyName: string;
  status: MembershipStatus;
  joinedAt: string;
  expiresAt: string | null;
  /** When an executive revoked it. The reason is only ever shown to the society's executives. */
  revokedAt: string | null;
};

// Executive review (H18CBANANA-11)

/** One item in GET /societies/{societyId}/applications: a pending application for the executive to review */
export type PendingApplicationResponse = {
  applicationId: string;
  displayName: string;
  appliedAt: string;
};

/** One item in GET /societies/{societyId}/members */
export type MemberResponse = {
  membershipId: string;
  displayName: string;
  joinedAt: string;
  expiresAt: string | null;
  status: MembershipStatus;
  /** Set once the membership is revoked, with the reason the executive gave (H18CBANANA-25) */
  revokedAt: string | null;
  revocationReason: string | null;
};

/** One item in GET /societies/{societyId}/executives; `you` marks the signed-in user's own role */
export type SocietyExecutiveResponse = {
  assignmentId: string;
  displayName: string;
  title: string;
  you: boolean;
};

/** Body of POST /societies/{societyId}/executives (president only) */
export type AssignExecutiveRequest = {
  membershipId: string;
  title: string;
};

/** Body of POST /societies/{societyId}/votes */
export type CreateVoteRequest = {
  title: string;
  description: string;
  opensAt: string;
  closesAt: string;
  eligibilityCutoff: string;
  options: string[];
};

/** Body of PUT /societies/{societyId}/votes/{voteId}, only allowed before anyone has voted */
export type UpdateVoteRequest = CreateVoteRequest;

export type VoteStatus = "DRAFT" | "OPEN" | "CLOSED" | "CANCELLED";

export type VoteOptionResponse = {
  optionId: string;
  label: string;
  position: number;
};

/** One item in GET /societies/{societyId}/votes, and the body of a created vote */
export type VoteResponse = {
  voteId: string;
  societyId: string;
  title: string;
  description: string;
  opensAt: string;
  closesAt: string;
  eligibilityCutoff: string;
  status: VoteStatus;
  options: VoteOptionResponse[];
  ballotCount: number;
};

/** GET .../votes/{voteId}/ballot and the 201 from POST .../ballots (H18CBANANA-27). Never says which option. */
export type MyBallotResponse = {
  voteId: string;
  voted: boolean;
  castAt: string | null;
};

/** One item in GET /executive/societies: a society the signed-in user runs, with its pending count */
export type ExecutiveSocietyResponse = {
  societyId: string;
  name: string;
  pendingApplications: number;
  status: SocietyStatus;
  suspensionReason: string | null;
};

/** GET .../votes/{voteId}/results (H18CBANANA-28). Totals only, never who chose what. */
export type VoteResultsResponse = {
  voteId: string;
  title: string;
  closesAt: string;
  closed: boolean;
  totalBallots: number;
  /** Null for a vote that closed before eligible counts were saved */
  eligibleVoters: number | null;
  /** Ballots out of eligible voters, from 0 to 1 */
  turnout: number | null;
  /** When the eligible count was taken */
  eligibleCountedAt: string | null;
  options: {
    optionId: string;
    label: string;
    position: number;
    votes: number;
  }[];
};

// Society events (H18CBANANA-21). Registering for one is H18CBANANA-22.

/** Who may register: the society's active members, or any current student */
export type EventEligibility = "MEMBERS_ONLY" | "ALL_STUDENTS";

export type EventStatus = "DRAFT" | "PUBLISHED" | "COMPLETED" | "CANCELLED";

/** Body of POST /societies/{societyId}/events and PUT /societies/{societyId}/events/{eventId} */
export type EventRequest = {
  title: string;
  location: string;
  startsAt: string;
  endsAt: string;
  capacity: number;
  eligibility: EventEligibility;
};

/** One item in GET /societies/{societyId}/events, and the body of a created, edited or cancelled event */
export type EventResponse = EventRequest & {
  eventId: string;
  societyId: string;
  status: EventStatus;
  /** Places taken so far */
  registeredCount: number;
  /** When an executive last edited or cancelled it, null if never */
  changedAt: string | null;
};

/** One item in GET /me/events: an event the student registered for that hasn't ended */
export type MyEventResponse = {
  eventId: string;
  societyId: string;
  societyName: string;
  title: string;
  location: string;
  startsAt: string;
  endsAt: string;
  status: EventStatus;
  changedAt: string | null;
  registeredAt: string;
};

// Event check-in (H18CBANANA-23)

/** One item in GET /societies/{societyId}/events (executives only). */
export type SocietyEventResponse = {
  eventId: string;
  title: string;
  location: string;
  startsAt: string;
  endsAt: string;
  status: "DRAFT" | "PUBLISHED" | "COMPLETED" | "CANCELLED";
  running: boolean;
};

/** One item in GET /societies/{societyId}/events/{eventId}/attendance. */
export type EventAttendanceResponse = {
  attendanceId: string;
  displayName: string;
  checkedInAt: string;
};

// Attendance export for Arc grant applications

/** One verified attendee on the export page. zIDs are only in the downloaded spreadsheet. */
export type AttendanceExportRow = {
  displayName: string;
  checkedInAt: string;
};

/** GET /societies/{societyId}/events/{eventId}/attendance/export (this society's executives, ended events) */
export type AttendanceExportResponse = {
  eventId: string;
  eventTitle: string;
  eventSlug: string;
  endsAt: string;
  total: number;
  attendees: AttendanceExportRow[];
};
