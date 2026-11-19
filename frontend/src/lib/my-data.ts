import {
  isArrayOf,
  isDateString,
  isObject,
  isString,
  oneOf,
  orNull,
} from "./validate";

// What GET /me/data returns: the stored account row, roles, and a count of each kind of record.

export const RECORD_KINDS = [
  "MEMBERSHIPS",
  "MEMBERSHIP_TERMS",
  "MEMBERSHIP_APPLICATIONS",
  "MEMBERSHIP_RENEWALS",
  "SOCIETY_REQUESTS",
  "EVENT_REGISTRATIONS",
  "EVENT_ATTENDANCE",
  "VOTE_PARTICIPATIONS",
  "CREDENTIAL_RESULTS",
  "CREDENTIAL_CHECK_LOG",
] as const;

export type RecordKind = (typeof RECORD_KINDS)[number];

export type MyDataResponse = {
  account: {
    displayName: string;
    studentIdentifier: string | null;
    email: string | null;
    status: string;
    createdAt: string;
  };
  roles: { role: string; societyName: string | null; title: string | null }[];
  /** kind can be one this frontend doesn't know yet; see knownRecords. */
  records: { kind: string; count: number }[];
};

/** Plain names for each kind of record, and what each one keeps. */
export const RECORD_DETAILS: Record<
  RecordKind,
  { label: string; kept: string }
> = {
  MEMBERSHIPS: {
    label: "Memberships",
    kept: "Society, status, start and end dates, a reference to your membership credential, and who revoked it and why, if it was revoked.",
  },
  MEMBERSHIP_TERMS: {
    label: "Membership history",
    kept: "Each period you were a member: when it started, when it expired or ended, and why (renewed, rejoined or revoked). Used to check who could vote.",
  },
  MEMBERSHIP_APPLICATIONS: {
    label: "Membership applications",
    kept: "Society, status, when you applied, and who reviewed it and when.",
  },
  MEMBERSHIP_RENEWALS: {
    label: "Membership renewals",
    kept: "Each request, its outcome and reason, who reviewed it, the new validity dates, and short-lived wallet offer details used to finish or recover the renewal.",
  },
  SOCIETY_REQUESTS: {
    label: "Society requests",
    kept: "Societies you asked to start, who reviewed them, and any rejection or suspension reason.",
  },
  EVENT_REGISTRATIONS: {
    label: "Event registrations",
    kept: "Events you registered for, when, and whether you cancelled.",
  },
  EVENT_ATTENDANCE: {
    label: "Event attendance",
    kept: "Events you were checked in to, when, and a link to that credential check.",
  },
  VOTE_PARTICIPATIONS: {
    label: "Votes you took part in",
    kept: "That you voted and a link to that credential check, not how you voted. Ballots are stored separately with no link to you.",
  },
  CREDENTIAL_RESULTS: {
    label: "Credential check results",
    kept: "The purpose, result and time of each check, and the application it was for. Never the credential itself.",
  },
  CREDENTIAL_CHECK_LOG: {
    label: "Credential check log",
    kept: "The action, result, reason code and time, with the society, event and request it was for. Kept to settle disputes. No claims or tokens.",
  },
};

const isRole = (value: unknown): value is MyDataResponse["roles"][number] =>
  isObject(value) &&
  isString(value.role) &&
  orNull(isString)(value.societyName) &&
  orNull(isString)(value.title);

const isRecordKind = oneOf(RECORD_KINDS);

const isRecords = (
  value: unknown,
): value is MyDataResponse["records"][number] =>
  isObject(value) &&
  isString(value.kind) &&
  typeof value.count === "number" &&
  Number.isInteger(value.count) &&
  value.count >= 0;

export function isMyDataResponse(value: unknown): value is MyDataResponse {
  if (!isObject(value) || !isObject(value.account)) return false;
  const account = value.account;
  return (
    isString(account.displayName) &&
    orNull(isString)(account.studentIdentifier) &&
    orNull(isString)(account.email) &&
    isString(account.status) &&
    isDateString(account.createdAt) &&
    isArrayOf(value.roles, isRole) &&
    isArrayOf(value.records, isRecords)
  );
}

/** The records this frontend can describe. A kind added by a newer backend is skipped, not an error. */
export function knownRecords(records: MyDataResponse["records"]) {
  return records.filter(
    (record): record is { kind: RecordKind; count: number } =>
      isRecordKind(record.kind),
  );
}
