"use client";

import { createProviderBackoff } from "@/lib/provider-backoff";

import { useEffect, useRef, useState } from "react";
import { QRCodeSVG } from "qrcode.react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { ApiError, apiFetch } from "@/lib/api";
import {
  readMembershipProof,
  startMembershipProof,
  type MembershipProofRequest,
  type MembershipProofResult,
  type SimulationOutcome,
} from "@/lib/membership-proof";

const outcomes: { value: SimulationOutcome; label: string }[] = [
  { value: "VALID", label: "Valid membership" },
  { value: "EXPIRED", label: "Expired credential" },
  { value: "REVOKED", label: "Revoked credential" },
  { value: "INVALID", label: "Invalid credential" },
  { value: "WRONG_SOCIETY", label: "Wrong society" },
  { value: "SERVICE_UNAVAILABLE", label: "Verifier unavailable" },
];

const time = (value: string) =>
  new Date(value).toLocaleString("en-AU", {
    timeZone: "Australia/Sydney",
    dateStyle: "medium",
    timeStyle: "medium",
  });

function problem(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 401) return "Sign in again to verify membership.";
    if (error.status === 403)
      return "Only current executives of this society can verify membership.";
    if (error.status === 429)
      return "Please wait a moment before starting another check.";
    if (error.status === 503)
      return "Membership verification is unavailable or has not been configured. Try again later.";
  }
  return "The membership check could not be confirmed. Try again.";
}

function resultMessage(result: MembershipProofResult) {
  switch (result.status) {
    case "VERIFIED":
      return "Current membership confirmed";
    case "PENDING":
      return "Waiting for the wallet";
    case "EXPIRED":
      return "This proof request has expired";
    case "UNAVAILABLE":
      return "Membership could not be confirmed. The verifier is unavailable.";
    case "REFUSED":
      switch (result.reasonCode) {
        case "FRESHNESS_CHECK_FAILED":
          return "Credential validity or freshness check failed";
        case "STATUS_CHECK_FAILED":
          return "Credential status check failed";
        case "SOCIETY_MISMATCH":
          return "The proof is not for this society";
        case "MEMBERSHIP_NOT_CURRENT":
          return "The membership is not current";
        default:
          return "The membership proof could not be verified";
      }
  }
}

/** Executive-only membership checks. The server makes every eligibility decision. */
export function MembershipProof({ societyId }: { societyId: string }) {
  const [request, setRequest] = useState<MembershipProofRequest>();
  const [result, setResult] = useState<MembershipProofResult>();
  const [error, setError] = useState<string>();
  const [starting, setStarting] = useState(false);
  const [retry, setRetry] = useState(0);
  const [simulation, setSimulation] = useState<{
    membershipId: string;
    outcome: SimulationOutcome;
  }>();
  const startController = useRef<AbortController | null>(null);
  const pollController = useRef<AbortController | null>(null);

  useEffect(() => () => startController.current?.abort(), []);

  async function start() {
    startController.current?.abort();
    pollController.current?.abort();
    const controller = new AbortController();
    startController.current = controller;
    setStarting(true);
    setRequest(undefined);
    setResult(undefined);
    setError(undefined);
    setSimulation(undefined);
    try {
      const created = await startMembershipProof(societyId, controller.signal);
      if (!controller.signal.aborted) setRequest(created);
    } catch (failure) {
      if (!controller.signal.aborted) setError(problem(failure));
    } finally {
      if (!controller.signal.aborted) setStarting(false);
    }
  }

  useEffect(() => {
    if (!request) return;
    const controller = new AbortController();
    pollController.current = controller;
    let timer: ReturnType<typeof setTimeout>;
    const deadline = Date.parse(request.expiresAt);
    let pendingSimulation = simulation;
    const retryDelay = createProviderBackoff();

    async function poll() {
      let keepPolling = true;
      let delay = 2_000;
      try {
        const submitted = pendingSimulation;
        pendingSimulation = undefined;
        const answer = await readMembershipProof(
          societyId,
          request!,
          controller.signal,
          submitted,
        );
        if (controller.signal.aborted) return;
        setResult(answer);
        delay = retryDelay(answer.status === "UNAVAILABLE");
        setError(undefined);
        keepPolling =
          answer.status === "PENDING" || answer.status === "UNAVAILABLE";
      } catch (failure) {
        if (controller.signal.aborted) return;
        setResult(undefined);
        setError(problem(failure));
        delay = retryDelay(true, failure);
        if (
          failure instanceof ApiError &&
          [401, 403, 404].includes(failure.status)
        )
          keepPolling = false;
      }
      // Always ask the server at the deadline, including when the wallet answered just before it.
      // Outages stop automatic retries shortly afterwards, without inventing a refusal or success.
      if (
        !controller.signal.aborted &&
        keepPolling &&
        Date.now() < deadline + 15_000
      ) {
        timer = setTimeout(
          poll,
          Math.min(delay, Math.max(0, deadline + 15_000 - Date.now())),
        );
      }
    }
    void poll();
    return () => {
      controller.abort();
      clearTimeout(timer);
    };
  }, [request, societyId, retry, simulation]);

  const waiting =
    request &&
    (!result || result.status === "PENDING" || result.status === "UNAVAILABLE");

  return (
    <div className="flex max-w-5xl flex-col gap-8">
      <PageHeading
        title="Verify membership"
        subtitle="Ask a student to share proof that they are a current member of this society."
        back={{
          href: `/my-society/${encodeURIComponent(societyId)}/applications`,
          label: "Manage your society",
        }}
      />
      <section className="flex flex-col gap-3">
        <h2 className="text-title-3">Information requested</h2>
        <ul className="list-disc pl-6 text-body">
          <li>Membership reference</li>
          <li>Society reference</li>
          <li>Current membership status</li>
        </ul>
        <p className="text-callout text-secondary-text">
          This check does not request a name, student number or other wallet
          details.
        </p>
      </section>
      {error && <AlertBanner variant="warning" title={error} />}
      {!request && (
        <Button className="self-start" disabled={starting} onClick={start}>
          {starting ? "Preparing check..." : "Start membership check"}
        </Button>
      )}
      {request?.simulated && (
        <AlertBanner
          variant="test-mode"
          title="TEST MODE: simulated membership proof"
        >
          This checks local test data. It is not evidence from a real wallet.
        </AlertBanner>
      )}
      {request && waiting && !request.simulated && (
        <section className="flex flex-col items-start gap-4 rounded-lg bg-grey-background p-6">
          <h2 className="text-title-3">Scan with the student&apos;s wallet</h2>
          <QRCodeSVG
            value={request.walletUri}
            size={200}
            title="Membership proof QR code"
            className="rounded-md bg-white p-2"
          />
          <Button href={request.walletUri} variant="secondary">
            Open credential wallet
          </Button>
          <p className="text-callout">
            Request expires {time(request.expiresAt)} (Sydney).
          </p>
        </section>
      )}
      {request?.simulated && waiting && (
        <Simulation societyId={societyId} onSubmit={setSimulation} />
      )}
      {result && (
        <AlertBanner
          variant={
            result.status === "VERIFIED"
              ? "success"
              : result.status === "PENDING"
                ? "info"
                : "warning"
          }
          title={resultMessage(result)}
        >
          {result.status === "VERIFIED"
            ? `Checked ${time(result.verifiedAt!)} (Sydney). This confirms membership at the time of this check only.`
            : result.status === "EXPIRED"
              ? "Start a check again to request a fresh proof."
              : undefined}
        </AlertBanner>
      )}
      {request && (
        <div className="flex flex-wrap gap-3">
          <Button
            variant="outline"
            onClick={() => {
              setSimulation(undefined);
              setResult(undefined);
              setRetry((value) => value + 1);
            }}
          >
            Check status again
          </Button>
          <Button variant="outline" onClick={start}>
            Start check again
          </Button>
        </div>
      )}
    </div>
  );
}

function Simulation({
  societyId,
  onSubmit,
}: {
  societyId: string;
  onSubmit: (answer: {
    membershipId: string;
    outcome: SimulationOutcome;
  }) => void;
}) {
  const [members, setMembers] = useState<
    { membershipId: string; displayName: string }[]
  >([]);
  const [error, setError] = useState(false);
  const [membershipId, setMembershipId] = useState("");
  const [outcome, setOutcome] = useState<SimulationOutcome>("VALID");
  useEffect(() => {
    const controller = new AbortController();
    apiFetch(`/societies/${encodeURIComponent(societyId)}/members`, {
      signal: controller.signal,
    })
      .then((response) => response.json() as Promise<unknown>)
      .then((value) => {
        if (
          !Array.isArray(value) ||
          !value.every(
            (member) =>
              typeof member?.membershipId === "string" &&
              typeof member?.displayName === "string",
          )
        )
          throw new Error("Invalid member list");
        if (!controller.signal.aborted) setMembers(value);
      })
      .catch(() => {
        if (!controller.signal.aborted) setError(true);
      });
    return () => controller.abort();
  }, [societyId]);
  return (
    <section className="flex flex-col items-start gap-4 rounded-lg bg-grey-background p-6">
      <h2 className="text-title-3">Answer with test data</h2>
      {error && (
        <AlertBanner
          variant="warning"
          title="Could not load test members. Refresh to retry."
        />
      )}
      <label className="flex flex-col gap-2">
        Test member
        <select
          className="rounded border bg-white p-2"
          value={membershipId}
          onChange={(event) => setMembershipId(event.target.value)}
        >
          <option value="">Choose a test member</option>
          {members.map((member) => (
            <option key={member.membershipId} value={member.membershipId}>
              {member.displayName}
            </option>
          ))}
        </select>
      </label>
      <label className="flex flex-col gap-2">
        Test outcome
        <select
          className="rounded border bg-white p-2"
          value={outcome}
          onChange={(event) =>
            setOutcome(event.target.value as SimulationOutcome)
          }
        >
          {outcomes.map((item) => (
            <option key={item.value} value={item.value}>
              {item.label}
            </option>
          ))}
        </select>
      </label>
      <Button
        disabled={!membershipId}
        onClick={() => onSubmit({ membershipId, outcome })}
      >
        Submit simulated proof
      </Button>
    </section>
  );
}
