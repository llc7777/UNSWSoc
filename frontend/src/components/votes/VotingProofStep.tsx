"use client";

import { createProviderBackoff } from "@/lib/provider-backoff";

import { useEffect, useRef, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { RequestedClaims } from "@/components/shared/RequestedClaims";
import { ApiError } from "@/lib/api";
import {
  MEMBERSHIP_CLAIMS,
  type MembershipProofRequest,
  type MembershipProofResult,
  type SimulationOutcome,
} from "@/lib/membership-proof";
import { readVotingProof, startVotingProof } from "@/lib/voting-proof";

const SIMULATED_OUTCOMES: { outcome: SimulationOutcome; label: string }[] = [
  { outcome: "VALID", label: "Valid credential" },
  { outcome: "EXPIRED", label: "Fails validity/freshness check" },
  { outcome: "REVOKED", label: "Fails status check" },
  { outcome: "WRONG_SOCIETY", label: "Credential for another society" },
];

// Asking again won't change these answers
const FINAL_STATUSES = [403, 404, 409, 428];

function refusal(result: MembershipProofResult) {
  if (result.status === "EXPIRED") {
    return "The membership check expired. Start it again.";
  }
  if (result.status === "UNAVAILABLE") {
    return result.reasonCode === "PROOF_NOT_RECORDED"
      ? "We couldn't save your membership check. Try again."
      : "We couldn't reach the membership verifier. Try again.";
  }
  switch (result.reasonCode) {
    case "FRESHNESS_CHECK_FAILED":
      return "Credential validity or freshness check failed.";
    case "STATUS_CHECK_FAILED":
      return "Credential status check failed.";
    case "SOCIETY_MISMATCH":
      return "That credential isn't for this society.";
    case "NOT_VOTERS_MEMBERSHIP":
      return "That credential belongs to someone else.";
    case "MEMBERSHIP_EXPIRED":
      return "That membership has expired, so it can't be used to vote.";
    case "MEMBERSHIP_REVOKED":
      return "That membership has been revoked, so it can't be used to vote.";
    case "MEMBERSHIP_NOT_STARTED":
      return "That membership hasn't started yet.";
    case "JOINED_AFTER_CUTOFF":
      return "That membership started after this vote's cut-off.";
    case "ACCOUNT_SUSPENDED":
      return "This account has been suspended, so it can't vote.";
    case "SOCIETY_SUSPENDED":
      return "This society is suspended, so voting is paused.";
    default:
      return "Your membership credential couldn't be verified.";
  }
}

/**
 * H18CBANANA-27: the voter shows their own membership credential before a ballot is accepted.
 * Reports a refusal to start (not eligible, already voted) through onFailed, so the ballot explains it.
 */
export function VotingProofStep({
  societyId,
  voteId,
  onVerified,
  onFailed,
  onCancel,
}: {
  societyId: string;
  voteId: string;
  onVerified: () => void;
  onFailed: (failure: unknown) => void;
  onCancel: () => void;
}) {
  const [request, setRequest] = useState<MembershipProofRequest>();
  const [problem, setProblem] = useState<string>();
  const [attempt, setAttempt] = useState(0);

  // Keep the latest callbacks without restarting the check when the parent re-renders
  const onVerifiedRef = useRef(onVerified);
  const onFailedRef = useRef(onFailed);
  useEffect(() => {
    onVerifiedRef.current = onVerified;
    onFailedRef.current = onFailed;
  });

  useEffect(() => {
    const controller = new AbortController();
    startVotingProof(societyId, voteId, controller.signal)
      .then((created) => {
        if (!controller.signal.aborted) setRequest(created);
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) onFailedRef.current(failure);
      });
    return () => controller.abort();
  }, [societyId, voteId, attempt]);

  useEffect(() => {
    // In test mode the outcome buttons answer directly; a background poll would only race them
    if (request === undefined || request.simulated) return;
    const controller = new AbortController();
    let timer: ReturnType<typeof setTimeout>;
    const deadline = Date.parse(request.expiresAt);
    // Whether the last ask failed to reach the server, so the end says why
    let unreachable = false;
    const retryDelay = createProviderBackoff();

    async function poll() {
      let delay = 2_000;
      try {
        const answer = await readVotingProof(
          societyId,
          voteId,
          request!,
          controller.signal,
        );
        if (controller.signal.aborted) return;
        unreachable = answer.status === "UNAVAILABLE";
        delay = retryDelay(unreachable);
        if (answer.status === "VERIFIED") {
          onVerifiedRef.current();
          return;
        }
        if (answer.status !== "PENDING" && answer.status !== "UNAVAILABLE") {
          setProblem(refusal(answer));
          return;
        }
      } catch (failure) {
        if (controller.signal.aborted) return;
        // A refusal won't change by asking again: hand it to the ballot to explain
        if (
          failure instanceof ApiError &&
          FINAL_STATUSES.includes(failure.status)
        ) {
          onFailedRef.current(failure);
          return;
        }
        unreachable = true;
        delay = retryDelay(true, failure);
      }
      // Ask once more just after the deadline, in case the wallet answered at the last moment
      if (Date.now() < deadline + 15_000)
        timer = setTimeout(
          poll,
          Math.min(delay, Math.max(0, deadline + 15_000 - Date.now())),
        );
      else
        setProblem(
          unreachable
            ? "We couldn't reach the server. Check your connection and try again."
            : "The membership check expired. Start it again.",
        );
    }
    void poll();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [request, societyId, voteId]);

  async function simulate(outcome: SimulationOutcome) {
    if (request === undefined) return;
    try {
      const answer = await readVotingProof(
        societyId,
        voteId,
        request,
        new AbortController().signal,
        outcome,
      );
      if (answer.status === "VERIFIED") onVerified();
      else if (answer.status !== "PENDING") setProblem(refusal(answer));
    } catch {
      setProblem("The membership check could not be confirmed. Try again.");
    }
  }

  function restart() {
    setProblem(undefined);
    setRequest(undefined);
    setAttempt((count) => count + 1);
  }

  return (
    <section
      aria-label="Membership check"
      className="flex w-full flex-col items-start gap-3 rounded-lg bg-grey-background p-4"
    >
      <p className="text-callout">
        Show your membership credential from your wallet to confirm you can
        vote.
      </p>
      <RequestedClaims
        claims={request?.requestedClaims ?? MEMBERSHIP_CLAIMS}
        purpose="To confirm you are a current member who can vote in this ballot. Your ballot is stored separately from who voted."
        headingLevel={4}
        onGrey
      />
      {problem !== undefined ? (
        <>
          <AlertBanner variant="warning" title={problem} />
          <Button variant="outline" onClick={restart}>
            Try again
          </Button>
        </>
      ) : request === undefined ? (
        <p className="text-footnote text-secondary-text">
          Preparing the membership check...
        </p>
      ) : request.simulated ? (
        <>
          <AlertBanner
            variant="test-mode"
            title="TEST MODE: simulated membership proof"
          >
            This checks local test data. It is not evidence from a real wallet.
          </AlertBanner>
          <div className="flex flex-wrap gap-2">
            {SIMULATED_OUTCOMES.map(({ outcome, label }) => (
              <Button
                key={outcome}
                variant="secondary"
                onClick={() => void simulate(outcome)}
              >
                {label}
              </Button>
            ))}
          </div>
        </>
      ) : (
        <>
          <QRCodeSVG
            value={request.walletUri}
            size={180}
            title="Voting membership proof QR code"
            className="rounded-md bg-white p-2"
          />
          <Button href={request.walletUri} variant="secondary">
            Open credential wallet
          </Button>
          <p className="text-footnote text-secondary-text">
            Waiting for your wallet...
          </p>
        </>
      )}
      <Button variant="outline" onClick={onCancel}>
        Cancel
      </Button>
    </section>
  );
}
