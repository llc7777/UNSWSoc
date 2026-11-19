import { apiFetch } from "./api";
import { isDateString as date, isObject as object } from "./validate";

export const MEMBERSHIP_CLAIMS = [
  "membership_id",
  "society_id",
  "member",
] as const;

/** Whether a request asks for exactly the membership claims, so screens can list MEMBERSHIP_CLAIMS. */
export function asksForMembershipClaims(claims: unknown) {
  return (
    Array.isArray(claims) &&
    claims.length === MEMBERSHIP_CLAIMS.length &&
    MEMBERSHIP_CLAIMS.every((claim) => claims.includes(claim))
  );
}

export type MembershipProofRequest = {
  requestId: string;
  walletUri: string;
  requestedClaims: string[];
  expiresAt: string;
  simulated: boolean;
};

export type MembershipProofResult = {
  requestId: string;
  status: "PENDING" | "VERIFIED" | "REFUSED" | "EXPIRED" | "UNAVAILABLE";
  reasonCode: string | null;
  simulated: boolean;
  verifiedAt: string | null;
};

export type SimulationOutcome =
  | "VALID"
  | "EXPIRED"
  | "REVOKED"
  | "INVALID"
  | "WRONG_SOCIETY"
  | "SERVICE_UNAVAILABLE";

function safeWalletUri(value: unknown, simulated: boolean): value is string {
  if (typeof value !== "string") return false;
  try {
    const uri = new URL(value);
    return simulated
      ? value.startsWith("urn:unswsoc:simulated-proof:")
      : (uri.protocol === "https:" || uri.protocol === "openid4vp:") &&
          !uri.username &&
          !uri.password;
  } catch {
    return false;
  }
}

// A stalled network call must not leave the screen polling forever.
async function json(path: string, signal: AbortSignal, body?: unknown) {
  const timeout = AbortSignal.timeout(10_000);
  const response = await apiFetch(path, {
    method: "POST",
    signal: AbortSignal.any([signal, timeout]),
    ...(body === undefined
      ? {}
      : {
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        }),
  });
  return response.json() as Promise<unknown>;
}

const base = (societyId: string) =>
  `/societies/${encodeURIComponent(societyId)}/membership-proofs`;

export async function startMembershipProof(
  societyId: string,
  signal: AbortSignal,
) {
  await apiFetch("/auth/csrf", {
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
  });
  const value = await json(base(societyId), signal);
  if (
    !object(value) ||
    typeof value.requestId !== "string" ||
    !/^[0-9a-f-]{36}$/i.test(value.requestId) ||
    typeof value.simulated !== "boolean" ||
    !date(value.expiresAt) ||
    !safeWalletUri(value.walletUri, value.simulated) ||
    !asksForMembershipClaims(value.requestedClaims)
  )
    throw new Error("Invalid membership proof request");
  return value as MembershipProofRequest;
}

export async function readMembershipProof(
  societyId: string,
  request: MembershipProofRequest,
  signal: AbortSignal,
  simulation?: { membershipId: string; outcome: SimulationOutcome },
): Promise<MembershipProofResult> {
  const value = await json(
    `${base(societyId)}/${encodeURIComponent(request.requestId)}/${simulation ? "simulate" : "result"}`,
    signal,
    simulation,
  );
  if (
    !object(value) ||
    value.requestId !== request.requestId ||
    value.simulated !== request.simulated ||
    !["PENDING", "VERIFIED", "REFUSED", "EXPIRED", "UNAVAILABLE"].includes(
      String(value.status),
    ) ||
    !(value.reasonCode === null || typeof value.reasonCode === "string") ||
    !(value.verifiedAt === null || date(value.verifiedAt)) ||
    (value.status === "VERIFIED" && !date(value.verifiedAt))
  )
    throw new Error("Invalid membership proof result");
  return value as MembershipProofResult;
}
