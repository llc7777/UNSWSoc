"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { QRCodeSVG } from "qrcode.react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { apiFetch } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { ApiErrorBody, SignInStartResponse } from "@/lib/types";
import { RefusalNotes, refusalDetailsFor } from "./refusal-details";

export const TICK_MS = 1000;

// RefusalReason codes from the backend (the contract with this map)
const REFUSALS: Record<string, string> = {
  CREDENTIAL_EXPIRED:
    "Your student credential has expired. Renew it in your wallet and try again.",
  CREDENTIAL_REVOKED: "Your student credential has been revoked.",
  CREDENTIAL_INVALID: "Your credential could not be verified.",
  ISSUER_UNTRUSTED: "Your credential could not be verified.",
  REQUEST_TIMED_OUT: "The sign-in request expired. Start again.",
  CREDENTIAL_UNVERIFIABLE:
    "Credentials can't be verified right now. Try again soon.",
};

const DEFAULT_REFUSAL = "Your credential could not be verified.";

type Phase =
  | { kind: "starting" }
  | { kind: "waiting"; request: SignInStartResponse }
  | { kind: "refused"; message: string; code?: string; simulated: boolean }
  | { kind: "expired" }
  | { kind: "error" };

type PollResult =
  | { kind: "pending" }
  | { kind: "signed-in" }
  | { kind: "refused"; code?: string };

function csrfHeader(): Record<string, string> {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
  return match ? { "X-XSRF-TOKEN": decodeURIComponent(match[1]) } : {};
}

async function startRequest() {
  await apiFetch("/auth/csrf");
  const response = await apiFetch("/auth/signin/start", { method: "POST" });
  return (await response.json()) as SignInStartResponse;
}

// Plain fetch so the refusal code in the 401 body can be read
async function pollResult(requestId: string): Promise<PollResult> {
  const response = await fetch("/api/auth/signin/result", {
    method: "POST",
    headers: {
      "Content-Type": "application/json",
      Accept: "application/json",
      ...csrfHeader(),
    },
    body: JSON.stringify({ requestId }),
    credentials: "same-origin",
  });
  if (response.status === 202) {
    return { kind: "pending" };
  }
  if (response.ok) {
    return { kind: "signed-in" };
  }
  if (response.status === 401) {
    const body = (await response
      .json()
      .catch(() => null)) as ApiErrorBody | null;
    return { kind: "refused", code: body?.code };
  }
  throw new Error(`Unexpected sign-in status ${response.status}`);
}

function claimLabel(claim: string) {
  const words = claim
    .replace(/[_.-]+/g, " ")
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

function countdown(msLeft: number) {
  const seconds = Math.max(0, Math.ceil(msLeft / 1000));
  return `${Math.floor(seconds / 60)}:${String(seconds % 60).padStart(2, "0")}`;
}

/** H18CBANANA-4: QR code + requested claims, polls the result until signed in, refused or expired. */
export function SignIn() {
  const router = useRouter();
  const { me, refresh } = useAuth();
  const [phase, setPhase] = useState<Phase>({ kind: "starting" });
  const [attempt, setAttempt] = useState(0);
  // Set when the request arrives and on every tick, never during render
  const [now, setNow] = useState(0);

  useEffect(() => {
    if (me !== null) {
      router.replace("/dashboard");
    }
  }, [me, router]);

  useEffect(() => {
    let cancelled = false;
    startRequest()
      .then((request) => {
        if (!cancelled) {
          setNow(Date.now());
          setPhase({ kind: "waiting", request });
        }
      })
      .catch(() => {
        if (!cancelled) {
          setPhase({ kind: "error" });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [attempt]);

  useEffect(() => {
    if (phase.kind !== "waiting") {
      return;
    }
    const { requestId, expiresAt } = phase.request;
    const deadline = Date.parse(expiresAt);
    let cancelled = false;
    let busy = false;

    const timer = setInterval(async () => {
      const current = Date.now();
      setNow(current);
      if (current >= deadline) {
        clearInterval(timer);
        setPhase({ kind: "expired" });
        return;
      }
      if (busy) {
        return;
      }
      busy = true;
      try {
        const result = await pollResult(requestId);
        if (cancelled) {
          return;
        }
        if (result.kind === "signed-in") {
          clearInterval(timer);
          await refresh();
          router.replace("/dashboard");
        } else if (result.kind === "refused") {
          clearInterval(timer);
          setPhase({
            kind: "refused",
            message: (result.code && REFUSALS[result.code]) || DEFAULT_REFUSAL,
            code: result.code,
            simulated: phase.request.simulated,
          });
        }
      } catch {
        // A dropped poll is retried on the next tick until the request expires
      } finally {
        busy = false;
      }
    }, TICK_MS);

    return () => {
      cancelled = true;
      clearInterval(timer);
    };
  }, [phase, refresh, router]);

  function startAgain() {
    setPhase({ kind: "starting" });
    setAttempt((count) => count + 1);
  }

  return (
    <div className="flex flex-col gap-8">
      <PageHeading
        title="Sign in"
        subtitle="Sign in with your UNSW student credential. We only ask for what we need."
      />
      {phase.kind === "starting" && (
        <StatusPanel icon="loading" title="Preparing your sign-in request..." />
      )}
      {phase.kind === "waiting" && (
        <Waiting
          request={phase.request}
          msLeft={Date.parse(phase.request.expiresAt) - now}
        />
      )}
      {phase.kind === "refused" && (
        <RefusedPanel
          code={phase.code}
          message={phase.message}
          simulated={phase.simulated}
          onAction={startAgain}
        />
      )}
      {phase.kind === "expired" && (
        <StatusPanel
          icon="warning"
          title="Request expired"
          message="Nothing was shared and no session was created."
          onAction={startAgain}
        />
      )}
      {phase.kind === "error" && (
        <StatusPanel
          icon="error"
          title="Can't start sign-in right now"
          message="UNSWSoc couldn't reach the sign-in service. Try again in a moment."
          onAction={startAgain}
        />
      )}
    </div>
  );
}

function Waiting({
  request,
  msLeft,
}: {
  request: SignInStartResponse;
  msLeft: number;
}) {
  return (
    <div className="flex flex-col gap-6">
      {request.simulated && (
        <AlertBanner variant="test-mode" title="TEST MODE">
          Results are simulated. Open the simulated wallet to answer this
          request.
        </AlertBanner>
      )}
      <div className="grid gap-8 md:grid-cols-2">
        <div className="flex flex-col items-center gap-4 rounded-lg bg-grey-background px-8 py-8 text-center">
          <div className="rounded-md bg-white p-4">
            <QRCodeSVG
              value={request.walletUri}
              size={220}
              title="Sign-in QR code"
            />
          </div>
          <p className="text-body-emphasised">
            Scan with your credential wallet
          </p>
          <a
            href={request.walletUri}
            className="focus-ring rounded-sm text-callout text-blue-status hover:underline"
          >
            Or open your wallet on this device
          </a>
          <p className="text-subheadline text-secondary-text">
            Expires in {countdown(msLeft)}
          </p>
          <div className="flex items-center gap-2 text-subheadline text-secondary-text">
            <StatusIcon variant="loading" className="size-5" />
            Waiting for your wallet...
          </div>
          {request.simulated && (
            <Button
              variant="secondary"
              href={`/simulated-wallet/${encodeURIComponent(request.requestId)}`}
              target="_blank"
              rel="noreferrer"
            >
              Open simulated wallet
            </Button>
          )}
        </div>
        <div className="flex flex-col gap-3">
          <h2 className="text-headline">This sign-in asks for</h2>
          {request.requestedClaims.map((claim) => (
            <DetailRow key={claim} variant="claim" label={claimLabel(claim)} />
          ))}
          <p className="text-subheadline text-secondary-text">
            Nothing else from your credential is shared with UNSWSoc.
          </p>
        </div>
      </div>
    </div>
  );
}

type StatusPanelProps = {
  icon: "loading" | "error" | "warning";
  title: string;
  message?: string;
  onAction?: () => void;
};

function StatusPanel({ icon, title, message, onAction }: StatusPanelProps) {
  return (
    <div className="mx-auto flex w-full max-w-lg flex-col items-center gap-4 rounded-lg bg-grey-background px-8 py-12 text-center">
      <StatusIcon variant={icon} className="size-16" />
      <h2 className="text-title-3">{title}</h2>
      {message !== undefined && (
        <p className="text-subheadline text-secondary-text">{message}</p>
      )}
      {onAction !== undefined && (
        <Button size="large" onClick={onAction}>
          Start again
        </Button>
      )}
    </div>
  );
}

// H18CBANANA-5: the refusal screens from Storyboard 2, built on the StatusPanel above
function RefusedPanel({
  code,
  message,
  simulated,
  onAction,
}: {
  code?: string;
  message: string;
  simulated: boolean;
  onAction: () => void;
}) {
  const { icon, title, notes } = refusalDetailsFor(code);
  return (
    <div className="flex flex-col items-center gap-4">
      {simulated && <StatusBadge variant="simulated" />}
      <StatusPanel
        icon={icon}
        title={title}
        message={message}
        onAction={onAction}
      />
      <RefusalNotes notes={notes} />
    </div>
  );
}
