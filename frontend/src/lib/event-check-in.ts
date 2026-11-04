import { apiFetch } from "./api";
import {
  MEMBERSHIP_CLAIMS,
  type MembershipProofRequest,
  type SimulationOutcome,
} from "./membership-proof";
import type { EventAttendanceResponse, SocietyEventResponse } from "./types";

export type EventCheckInRequest = MembershipProofRequest;

export type EventCheckInResult = {
  requestId: string;
  status:
    | "PENDING"
    | "ADMITTED"
    | "ALREADY_CHECKED_IN"
    | "REFUSED"
    | "EXPIRED"
    | "UNAVAILABLE";
  reasonCode: string | null;
  simulated: boolean;
  checkedInAt: string | null;
  attendeeName: string | null;
};

export type CheckInSimulation = {
  membershipId: string;
  outcome: SimulationOutcome;
};

function object(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

function date(value: unknown): value is string {
  return typeof value === "string" && Number.isFinite(Date.parse(value));
}

async function json(
  path: string,
  signal: AbortSignal,
  method = "GET",
  body?: unknown,
): Promise<unknown> {
  const response = await apiFetch(path, {
    method,
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
    ...(body === undefined
      ? {}
      : {
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        }),
  });
  return response.json();
}

const eventsPath = (societyId: string) =>
  `/societies/${encodeURIComponent(societyId)}/events`;

const eventPath = (societyId: string, eventId: string) =>
  `${eventsPath(societyId)}/${encodeURIComponent(eventId)}`;

export async function loadCheckInEvents(
  societyId: string,
  signal: AbortSignal,
): Promise<SocietyEventResponse[]> {
  const value = await json(`${eventsPath(societyId)}/check-in`, signal);
  if (
    !Array.isArray(value) ||
    !value.every(
      (event) =>
        object(event) &&
        typeof event.eventId === "string" &&
        typeof event.title === "string" &&
        typeof event.location === "string" &&
        date(event.startsAt) &&
        date(event.endsAt) &&
        ["DRAFT", "PUBLISHED", "COMPLETED", "CANCELLED"].includes(
          String(event.status),
        ) &&
        typeof event.running === "boolean",
    )
  )
    throw new Error("Invalid event list");
  return value;
}

export async function loadEventAttendance(
  societyId: string,
  eventId: string,
  signal: AbortSignal,
): Promise<EventAttendanceResponse[]> {
  const value = await json(
    `${eventPath(societyId, eventId)}/attendance`,
    signal,
  );
  if (
    !Array.isArray(value) ||
    !value.every(
      (entry) =>
        object(entry) &&
        typeof entry.attendanceId === "string" &&
        typeof entry.displayName === "string" &&
        date(entry.checkedInAt),
    )
  )
    throw new Error("Invalid attendance list");
  return value;
}

function safeWalletUri(value: unknown, simulated: boolean): value is string {
  if (typeof value !== "string") return false;
  try {
    const uri = new URL(value);
    return simulated
      ? value.startsWith("urn:unswsoc:simulated-check-in:")
      : ["https:", "openid4vp:"].includes(uri.protocol) &&
          !uri.username &&
          !uri.password;
  } catch {
    return false;
  }
}

export async function startEventCheckIn(
  societyId: string,
  eventId: string,
  signal: AbortSignal,
): Promise<EventCheckInRequest> {
  await apiFetch("/auth/csrf", {
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  });
  const value = await json(
    `${eventPath(societyId, eventId)}/check-ins`,
    signal,
    "POST",
  );
  const claims = object(value) ? value.requestedClaims : undefined;
  if (
    !object(value) ||
    typeof value.requestId !== "string" ||
    !/^[0-9a-f-]{36}$/i.test(value.requestId) ||
    typeof value.simulated !== "boolean" ||
    !date(value.expiresAt) ||
    !safeWalletUri(value.walletUri, value.simulated) ||
    !Array.isArray(claims) ||
    claims.length !== MEMBERSHIP_CLAIMS.length ||
    !MEMBERSHIP_CLAIMS.every((claim) => claims.includes(claim))
  )
    throw new Error("Invalid event check-in request");
  return value as EventCheckInRequest;
}

export async function readEventCheckIn(
  societyId: string,
  eventId: string,
  request: EventCheckInRequest,
  signal: AbortSignal,
  simulation?: CheckInSimulation,
): Promise<EventCheckInResult> {
  const value = await json(
    `${eventPath(societyId, eventId)}/check-ins/${encodeURIComponent(request.requestId)}/${simulation ? "simulate" : "result"}`,
    signal,
    "POST",
    simulation,
  );
  if (
    !object(value) ||
    value.requestId !== request.requestId ||
    value.simulated !== request.simulated ||
    ![
      "PENDING",
      "ADMITTED",
      "ALREADY_CHECKED_IN",
      "REFUSED",
      "EXPIRED",
      "UNAVAILABLE",
    ].includes(String(value.status)) ||
    !(value.reasonCode === null || typeof value.reasonCode === "string") ||
    !(value.checkedInAt === null || date(value.checkedInAt)) ||
    !(value.attendeeName === null || typeof value.attendeeName === "string") ||
    (["ADMITTED", "ALREADY_CHECKED_IN"].includes(String(value.status)) &&
      (!date(value.checkedInAt) || typeof value.attendeeName !== "string"))
  )
    throw new Error("Invalid event check-in result");
  return value as EventCheckInResult;
}
