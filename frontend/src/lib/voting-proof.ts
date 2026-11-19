import { apiFetch } from "./api";
import {
  asksForMembershipClaims,
  type MembershipProofRequest,
  type MembershipProofResult,
  type SimulationOutcome,
} from "./membership-proof";

// The voter's own membership check before a ballot (H18CBANANA-27). Same shapes as the executive check.

const STATUSES = ["PENDING", "VERIFIED", "REFUSED", "EXPIRED", "UNAVAILABLE"];

const base = (societyId: string, voteId: string) =>
  `/societies/${encodeURIComponent(societyId)}/votes/${encodeURIComponent(voteId)}/proofs`;

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

// Never offer a wallet link the server didn't mean to send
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

// A stalled network call must not leave the step waiting forever
async function post(path: string, signal: AbortSignal, body?: unknown) {
  const response = await apiFetch(path, {
    method: "POST",
    signal: AbortSignal.any([signal, AbortSignal.timeout(10_000)]),
    ...(body === undefined
      ? {}
      : {
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        }),
  });
  return (await response.json()) as unknown;
}

export async function startVotingProof(
  societyId: string,
  voteId: string,
  signal: AbortSignal,
): Promise<MembershipProofRequest> {
  const value = await post(base(societyId, voteId), signal);
  if (
    !isRecord(value) ||
    typeof value.requestId !== "string" ||
    typeof value.simulated !== "boolean" ||
    typeof value.expiresAt !== "string" ||
    !Number.isFinite(Date.parse(value.expiresAt)) ||
    !safeWalletUri(value.walletUri, value.simulated) ||
    !asksForMembershipClaims(value.requestedClaims)
  )
    throw new Error("Invalid voting proof request");
  return value as MembershipProofRequest;
}

/** Polls for the wallet's answer, or in test mode answers for the voter's own membership. */
export async function readVotingProof(
  societyId: string,
  voteId: string,
  request: MembershipProofRequest,
  signal: AbortSignal,
  outcome?: SimulationOutcome,
): Promise<MembershipProofResult> {
  const value = await post(
    `${base(societyId, voteId)}/${encodeURIComponent(request.requestId)}/${outcome ? "simulate" : "result"}`,
    signal,
    outcome ? { outcome } : undefined,
  );
  if (
    !isRecord(value) ||
    value.requestId !== request.requestId ||
    !STATUSES.includes(String(value.status))
  )
    throw new Error("Invalid voting proof result");
  return value as MembershipProofResult;
}
