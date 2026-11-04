import { ApiError, apiFetch } from "./api";
import type {
  MembershipRenewal,
  RenewalEligibility,
  RenewalPolicy,
} from "./renewal-types";

const base = (societyId: string) =>
  `/societies/${encodeURIComponent(societyId)}`;
const operation = (societyId: string, renewalId: string) =>
  `${base(societyId)}/renewals/${encodeURIComponent(renewalId)}`;
const object = (value: unknown): value is Record<string, unknown> =>
  typeof value === "object" && value !== null;
const date = (value: unknown) =>
  typeof value === "string" && Number.isFinite(Date.parse(value));
const optionalDate = (value: unknown) => value === null || date(value);

async function json(
  path: string,
  signal: AbortSignal,
  method = "GET",
  body?: unknown,
  prepare = false,
): Promise<unknown> {
  const requestSignal = () =>
    AbortSignal.any([signal, AbortSignal.timeout(10_000)]);
  if (
    prepare ||
    (method !== "GET" && !/(?:^|;\s*)XSRF-TOKEN=/.test(document.cookie))
  )
    await apiFetch("/auth/csrf", { signal: requestSignal() });
  return (
    await apiFetch(path, {
      method,
      signal: requestSignal(),
      ...(body === undefined
        ? {}
        : {
            headers: { "Content-Type": "application/json" },
            body: JSON.stringify(body),
          }),
    })
  ).json();
}

function renewal(
  value: unknown,
  societyId?: string,
  owned = true,
): MembershipRenewal {
  if (
    !object(value) ||
    typeof value.renewalId !== "string" ||
    typeof value.societyId !== "string" ||
    (societyId !== undefined && value.societyId !== societyId) ||
    typeof value.societyName !== "string" ||
    typeof value.memberName !== "string" ||
    ![
      "PENDING_APPROVAL",
      "APPROVED",
      "OFFERED",
      "ISSUED",
      "REJECTED",
      "FAILED",
      "EXPIRED",
      "UNAVAILABLE",
    ].includes(String(value.status)) ||
    !date(value.requestedAt) ||
    !optionalDate(value.previousExpiry) ||
    !optionalDate(value.newExpiry) ||
    !(value.reasonCode === null || typeof value.reasonCode === "string") ||
    !(
      value.rejectionReason === undefined ||
      value.rejectionReason === null ||
      typeof value.rejectionReason === "string"
    ) ||
    !optionalDate(value.offerExpiresAt) ||
    typeof value.simulated !== "boolean" ||
    !(
      value.walletUri === null ||
      safeRenewalUri(value.walletUri, value.simulated)
    ) ||
    (value.status === "ISSUED" && !date(value.newExpiry)) ||
    (owned &&
      value.status === "OFFERED" &&
      (value.walletUri === null || !date(value.offerExpiresAt)))
  ) {
    throw new Error("Invalid membership renewal response");
  }
  return value as MembershipRenewal;
}

function safeRenewalUri(value: unknown, simulated: boolean): value is string {
  if (typeof value !== "string") return false;
  try {
    const uri = new URL(value);
    return (
      !uri.username &&
      !uri.password &&
      (simulated
        ? uri.protocol === "unswsoc-simulated-renewal:"
        : ["https:", "openid-credential-offer:"].includes(uri.protocol))
    );
  } catch {
    return false;
  }
}

export async function loadRenewalEligibility(
  societyId: string,
  signal: AbortSignal,
): Promise<RenewalEligibility> {
  const value = await json(`${base(societyId)}/renewal-eligibility`, signal);
  if (
    !object(value) ||
    value.societyId !== societyId ||
    typeof value.societyName !== "string" ||
    !(value.membershipId === null || typeof value.membershipId === "string") ||
    typeof value.eligible !== "boolean" ||
    !(value.reasonCode === null || typeof value.reasonCode === "string") ||
    !optionalDate(value.windowOpensAt) ||
    !optionalDate(value.currentExpiry) ||
    !optionalDate(value.proposedExpiry) ||
    typeof value.approvalRequired !== "boolean" ||
    typeof value.simulated !== "boolean"
  )
    throw new Error("Invalid renewal eligibility");
  if (value.renewal !== null) renewal(value.renewal, societyId);
  return value as RenewalEligibility;
}

export async function requestRenewal(societyId: string, signal: AbortSignal) {
  return renewal(
    await json(`${base(societyId)}/renewals`, signal, "POST", undefined, true),
    societyId,
  );
}

export async function renewalAction(
  societyId: string,
  renewalId: string,
  action: "offer" | "result" | "simulate" | "approve" | "reject",
  signal: AbortSignal,
  body?: unknown,
) {
  const value = renewal(
    await json(
      `${operation(societyId, renewalId)}/${action}`,
      signal,
      "POST",
      body,
      action !== "result",
    ),
    societyId,
    action !== "approve" && action !== "reject",
  );
  if (value.renewalId !== renewalId)
    throw new Error("Renewal response belongs to another request");
  return value;
}

export async function loadPendingRenewals(
  societyId: string,
  signal: AbortSignal,
) {
  const value = await json(`${base(societyId)}/renewals`, signal);
  if (!Array.isArray(value)) throw new Error("Invalid renewal queue");
  return value.map((item) => renewal(item, societyId, false));
}

export async function renewalPolicy(
  societyId: string,
  signal: AbortSignal,
  update?: RenewalPolicy,
): Promise<RenewalPolicy> {
  const value = await json(
    `${base(societyId)}/renewal-policy`,
    signal,
    update ? "PUT" : "GET",
    update,
    Boolean(update),
  );
  if (
    !object(value) ||
    typeof value.enabled !== "boolean" ||
    typeof value.approvalRequired !== "boolean" ||
    !Number.isInteger(value.windowDays) ||
    Number(value.windowDays) < 1 ||
    Number(value.windowDays) > 365
  )
    throw new Error("Invalid renewal policy");
  return value as RenewalPolicy;
}

export function renewalProblem(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 401)
      return "Sign in again to manage membership renewals.";
    if (error.status === 403)
      return "You do not have permission to manage this renewal.";
    if (error.status === 404)
      return "This membership or renewal is no longer available.";
    if (error.status === 409)
      return "The renewal changed or is no longer eligible. Refresh its status before trying again.";
    if (error.status === 400) return "Check the renewal details and try again.";
    if (error.status === 503)
      return "The credential service is unavailable. Retry without starting another renewal.";
  }
  return "The renewal could not be confirmed. Refresh its status before trying again.";
}

export function renewalReason(code: string | null) {
  switch (code) {
    case "RENEWAL_DISABLED":
      return "This society has disabled membership renewal.";
    case "MEMBERSHIP_NOT_CURRENT":
      return "Only a current membership can use this renewal process.";
    case "MEMBERSHIP_EXPIRED":
      return "This membership has expired. Visit the society page to apply to rejoin.";
    case "NO_EXPIRY":
      return "This membership has no expiry date and does not need renewal.";
    case "OUTSIDE_RENEWAL_WINDOW":
      return "The renewal window is not open yet.";
    case "INITIAL_CREDENTIAL_NOT_LINKED":
      return "Your original membership credential is not linked. Contact the society before renewing.";
    case "RENEWAL_IN_PROGRESS":
      return "A renewal is already in progress. Continue the request below.";
    case "PROVIDER_UNAVAILABLE":
      return "The credential service is unavailable. Your membership expiry has not changed.";
    default:
      return "Renewal is not currently available. Refresh to check again.";
  }
}
