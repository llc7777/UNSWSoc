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
import { TextTile } from "@/components/shared/TextTile";
import { ApiResponseError, apiFetch, readJson } from "@/lib/api";
import { cn } from "@/lib/cn";
import { formatSydneyDate } from "@/lib/dates";
import { isMeResponse, useAuth } from "@/lib/auth";
import type {
  ApiErrorBody,
  SignInResultResponse,
  SignInStartResponse,
} from "@/lib/types";
import { isArrayOf, isDateString, isObject, isString } from "@/lib/validate";
import { RefusalNotes, refusalDetailsFor } from "./refusal-details";

export const TICK_MS = 1000;

// RefusalReason codes from the backend (the contract with this map)
const REFUSALS: Record<string, string> = {
  // H18CBANANA-54: these codes cover more than expiry and revocation, so say which check failed
  CREDENTIAL_EXPIRED:
    "Your credential isn't within its valid dates, or the proof from your wallet was too old or dated in the future. Check your wallet and your device's date and time, then try again.",
  CREDENTIAL_REVOKED:
    "Your credential's status couldn't be confirmed. It may be suspended or no longer valid, or its status record couldn't be checked. Contact UNSW if this keeps happening.",
  CREDENTIAL_INVALID: "Your credential could not be verified.",
  ISSUER_UNTRUSTED: "Your credential could not be verified.",
  ACCOUNT_SUSPENDED:
    "This account has been suspended. Contact an administrator.",
  REQUEST_TIMED_OUT: "The sign-in request expired. Start again.",
  CREDENTIAL_UNVERIFIABLE:
    "Credentials can't be verified right now. Try again soon.",
};

const DEFAULT_REFUSAL = "Your credential could not be verified.";

// Friendly names for the claims in PresentationProfile.STUDENT_SIGN_IN (backend)
const CLAIM_LABELS: Record<string, string> = {
  enrolled: "Current enrolment status",
  student_id: "Student identifier",
  institution_id: "Institution",
};

type Screen =
  | { kind: "starting" }
  // deadline is the browser time at which the backend's expiresAt is reached
  | { kind: "signing-in"; request: SignInStartResponse; deadline: number }
  | { kind: "account-ready"; studentId: string; verifiedAt: Date }
  | { kind: "refused"; message: string; code?: string; simulated: boolean }
  | { kind: "expired" }
  | { kind: "error" };

type PollResult =
  | { kind: "pending" }
  | { kind: "signed-in"; result: SignInResultResponse }
  | { kind: "refused"; code?: string };

function csrfHeader(): Record<string, string> {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
  return match ? { "X-XSRF-TOKEN": decodeURIComponent(match[1]) } : {};
}

// How long a pending answer is trusted past the deadline before showing "expired".
// Covers the Date header's one-second rounding and the time a request takes.
export const DEADLINE_GRACE_MS = 2000;

// A result check that takes longer than this is abandoned, so a stalled request can
// never hold up the next check or the expired screen.
export const POLL_TIMEOUT_MS = 5000;

function isSignInStart(value: unknown): value is SignInStartResponse {
  return (
    isObject(value) &&
    isString(value.requestId) &&
    isString(value.walletUri) &&
    isDateString(value.expiresAt) &&
    isArrayOf(value.requestedClaims, isString) &&
    typeof value.simulated === "boolean"
  );
}

function isSignInResult(value: unknown): value is SignInResultResponse {
  if (!isObject(value)) return false;
  // Kept as a plain object: once isMeResponse narrows value, its extra fields are no longer visible
  const fields = value;
  return (
    isMeResponse(value) &&
    typeof fields.firstSignIn === "boolean" &&
    isString(fields.studentId) &&
    isDateString(fields.verifiedAt)
  );
}

async function startRequest() {
  await apiFetch("/auth/csrf");
  const response = await apiFetch("/auth/signin/start", { method: "POST" });
  const receivedAt = Date.now();
  const request = await readJson(response, "/auth/signin/start", isSignInStart);
  return {
    request,
    deadline: Date.parse(request.expiresAt) - clockOffset(response, receivedAt),
  };
}

// H18CBANANA-56: the browser's clock can differ from the backend's, so the countdown is
// measured on backend time. The backend writes the Date header as it sends the response,
// after any processing, so it is compared with when the response arrived, not when the
// request was sent. The header is rounded down to the second, hence +500.
function clockOffset(response: Response, receivedAt: number) {
  const serverTime = Date.parse(response.headers.get("Date") ?? "");
  return Number.isNaN(serverTime) ? 0 : serverTime + 500 - receivedAt;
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
    signal: AbortSignal.timeout(POLL_TIMEOUT_MS),
  });
  if (response.status === 202) {
    return { kind: "pending" };
  }
  if (response.ok) {
    const result = await readJson(
      response,
      "/auth/signin/result",
      isSignInResult,
    );
    return { kind: "signed-in", result };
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
  if (CLAIM_LABELS[claim] !== undefined) {
    return CLAIM_LABELS[claim];
  }
  const words = claim
    .replace(/[_.-]+/g, " ")
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

function formatTime(msLeft: number) {
  const totalSeconds = Math.max(0, Math.ceil(msLeft / 1000));
  const minutes = Math.floor(totalSeconds / 60);
  const seconds = totalSeconds % 60;
  return `${String(minutes).padStart(2, "0")}:${String(seconds).padStart(2, "0")}`;
}

/**
 * H18CBANANA-4 at /sign-in: QR code + requested claims -> polls the result until
 * signed in, refused (H18CBANANA-5) or expired. A first sign-in shows what the new
 * account stores before going to the dashboard. The welcome screen is Landing.tsx at /.
 */
export function SignInFlow() {
  const router = useRouter();
  const { me, refresh } = useAuth();
  const [screen, setScreen] = useState<Screen>({ kind: "starting" });
  // Bumped by every "Start again" so the start effect runs again
  const [attempt, setAttempt] = useState(0);
  // Set when the request arrives and on every tick, never during render
  const [now, setNow] = useState(0);

  useEffect(() => {
    if (me !== null) {
      router.replace("/dashboard");
    }
  }, [me, router]);

  // Start a request with the backend
  useEffect(() => {
    let cancelled = false;
    startRequest()
      .then(({ request, deadline }) => {
        if (!cancelled) {
          setNow(Date.now());
          setScreen({ kind: "signing-in", request, deadline });
        }
      })
      .catch(() => {
        if (!cancelled) {
          setScreen({ kind: "error" });
        }
      });
    return () => {
      cancelled = true;
    };
  }, [attempt]);

  // Tick the countdown and poll for the wallet's answer
  useEffect(() => {
    if (screen.kind !== "signing-in") {
      return;
    }
    const { requestId, simulated } = screen.request;
    const { deadline } = screen;
    let cancelled = false;
    let busy = false;
    let finished = false;

    // Called when a check has no final answer. Past the deadline (plus grace for clock
    // rounding) the backend should have answered, so stop and show the expired screen.
    function giveUpIfPastDeadline() {
      if (!cancelled && Date.now() >= deadline + DEADLINE_GRACE_MS) {
        finished = true;
        clearInterval(timer);
        setScreen({ kind: "expired" });
      }
    }

    // H18CBANANA-56: one request in flight at a time. Keep checking through the deadline
    // and let the backend decide the outcome, so a wallet answer near expiry still counts.
    async function tick() {
      setNow(Date.now());
      if (busy || finished) {
        return;
      }
      busy = true;
      let poll: PollResult;
      try {
        poll = await pollResult(requestId);
      } catch (error) {
        // A 200 the page can't read means the request is already used up, so checking
        // again can't help: end on the error screen, where the student can start over
        if (error instanceof ApiResponseError) {
          finished = true;
          if (!cancelled) {
            setScreen({ kind: "error" });
          }
          return;
        }
        // A dropped or timed-out poll is retried on the next tick until the deadline
        // has passed, then ends on the expired screen
        giveUpIfPastDeadline();
        return;
      } finally {
        busy = false;
      }
      if (cancelled) {
        return;
      }
      if (poll.kind === "pending") {
        giveUpIfPastDeadline();
        return;
      }

      // A final answer uses up the request: no more checks from the timer or from the
      // tab becoming visible, and nothing after this point can show "expired".
      finished = true;
      clearInterval(timer);
      if (poll.kind === "refused") {
        setScreen({
          kind: "refused",
          message: (poll.code && REFUSALS[poll.code]) || DEFAULT_REFUSAL,
          code: poll.code,
          simulated,
        });
        return;
      }
      if (poll.result.firstSignIn) {
        // Show what was stored first. refresh() runs on "Go to my dashboard",
        // since a signed-in `me` redirects straight to the dashboard.
        setScreen({
          kind: "account-ready",
          studentId: poll.result.studentId,
          verifiedAt: new Date(poll.result.verifiedAt),
        });
        return;
      }
      // refresh() never throws: if /auth/me fails, the dashboard's shell shows the retry screen
      await refresh();
      router.replace("/dashboard");
    }

    const timer = setInterval(tick, TICK_MS);
    // Background tabs throttle timers, so check straight away when the user comes back
    function onVisible() {
      if (document.visibilityState === "visible") {
        void tick();
      }
    }
    document.addEventListener("visibilitychange", onVisible);

    return () => {
      cancelled = true;
      clearInterval(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [screen, refresh, router]);

  function startAgain() {
    setScreen({ kind: "starting" });
    setAttempt((count) => count + 1);
  }

  async function goToDashboard() {
    await refresh();
    router.replace("/dashboard");
  }

  if (screen.kind === "starting") {
    return (
      <StatusPanel icon="loading" title="Preparing your sign-in request..." />
    );
  }

  if (screen.kind === "expired") {
    return (
      <StatusPanel
        icon="warning"
        title="This sign-in request has expired"
        message="Nothing was shared and no session was created."
        onAction={startAgain}
      />
    );
  }

  if (screen.kind === "error") {
    return (
      <StatusPanel
        icon="error"
        title="Can't start sign-in right now"
        message="UNSWSoc couldn't reach the sign-in service. Try again in a moment."
        onAction={startAgain}
      />
    );
  }

  if (screen.kind === "refused") {
    return (
      <RefusedPanel
        code={screen.code}
        message={screen.message}
        simulated={screen.simulated}
        onAction={startAgain}
      />
    );
  }

  if (screen.kind === "account-ready") {
    return (
      <AccountReady
        studentId={screen.studentId}
        verifiedAt={screen.verifiedAt}
        onContinue={goToDashboard}
      />
    );
  }

  return <SigningIn request={screen.request} msLeft={screen.deadline - now} />;
}

function SigningIn({
  request,
  msLeft,
}: {
  request: SignInStartResponse;
  msLeft: number;
}) {
  return (
    <div className="align-center">
      <PageHeading
        className="ml-10 mb-6"
        title="Sign in with your student credential"
        subtitle="Scan the QR code with your UNSW wallet, or open the request on this device."
      />
      {request.simulated && (
        <AlertBanner
          className="mx-10 mb-6"
          variant="test-mode"
          title="TEST MODE"
        >
          Results are simulated. Open the simulated wallet to answer this
          request.
        </AlertBanner>
      )}
      <div className="grid items-start gap-10 md:grid-cols-[minmax(0,17rem)_minmax(0,1fr)] ml-10">
        {/* Left: Credential Request Panel */}
        <section className="flex flex-col items-center gap-5 rounded-lg bg-grey-background p-6 text-center">
          <h2 className="text-title-3">Scan with your wallet</h2>
          <div className="rounded-md bg-white p-2">
            <QRCodeSVG
              value={request.walletUri}
              size={200}
              className="size-44"
              title="Sign-in QR code"
            />
          </div>
          <p className="text-callout text-secondary-text">
            Or open the request on this device
          </p>
          <Button variant="secondary" href={request.walletUri}>
            Open credential wallet
          </Button>
          {request.simulated && (
            <Button
              variant="outline"
              href={`/simulated-wallet/${encodeURIComponent(request.requestId)}`}
              target="_blank"
              rel="noreferrer"
            >
              Open simulated wallet
            </Button>
          )}
          <StatusBadge variant="pending">
            Request expires in {formatTime(msLeft)}
          </StatusBadge>
          <div className="flex items-center gap-2 text-subheadline text-secondary-text">
            <StatusIcon variant="loading" className="size-5" />
            Waiting for your wallet...
          </div>
        </section>

        {/* Right: information requested */}
        <div className="flex max-w-md flex-col gap-3">
          <TextTile title="Information requested" className="self-start">
            Only these {request.requestedClaims.length} claims are requested.
            Nothing else in your credential is shared.
          </TextTile>
          {request.requestedClaims.map((claim) => (
            <DetailRow key={claim} variant="claim" label={claimLabel(claim)} />
          ))}
          <AlertBanner
            variant="info"
            title="Your raw credential is never stored"
          >
            Requested by myUNSW Societies and verified through EDU_VC.
          </AlertBanner>
        </div>
      </div>
    </div>
  );
}

// H18CBANANA-4: first sign-in. Both rows come from the database: the student identifier stored on the account
// (User.forStudentId) and the time this sign-in's verification was saved. The enrolment claim
// itself is not stored, and the sign-in profile has no name claim.
function AccountReady({
  studentId,
  verifiedAt,
  onContinue,
}: {
  studentId: string;
  verifiedAt: Date;
  onContinue: () => void;
}) {
  return (
    <div className="mx-auto mt-16 flex w-full max-w-xl flex-col items-center gap-8">
      <section className="flex w-full flex-col items-center gap-6 rounded-lg bg-grey-background p-12 text-center">
        <StatusIcon variant="success" className="size-14" />
        <h2 className="text-title-3">Welcome. Your account is ready</h2>
        <p className="text-callout text-secondary-text">
          This is your first sign-in, so we created your account. It stores only
          your student identifier.
        </p>
        <Button onClick={onContinue}>Go to my dashboard</Button>
      </section>
      <div className="flex w-full max-w-md flex-col gap-3">
        <DetailRow label="Student identifier" value={studentId} />
        <DetailRow
          label="Enrolment status"
          value={`Current · verified ${formatSydneyDate(verifiedAt)}`}
        />
        <p className="text-subheadline text-secondary-text">
          Your enrolment is checked each time you sign in and isn&apos;t stored.
        </p>
      </div>
    </div>
  );
}

type StatusPanelProps = {
  icon: "loading" | "error" | "warning";
  title: string;
  message?: string;
  onAction?: () => void;
  className?: string;
};

function StatusPanel({
  icon,
  title,
  message,
  onAction,
  className,
}: StatusPanelProps) {
  return (
    <section
      className={cn(
        "mx-auto mt-16 flex w-full max-w-xl flex-col items-center gap-6 rounded-lg bg-grey-background p-12 text-center",
        className,
      )}
    >
      <StatusIcon variant={icon} className="size-14" />
      <h2 className="text-title-3">{title}</h2>
      {message !== undefined && (
        <p className="text-callout text-secondary-text">{message}</p>
      )}
      {onAction !== undefined && (
        <Button onClick={onAction}>Start again</Button>
      )}
    </section>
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
    <div className="mt-16 flex flex-col items-center gap-4">
      {simulated && <StatusBadge variant="simulated" />}
      <StatusPanel
        className="mt-0"
        icon={icon}
        title={title}
        message={message}
        onAction={onAction}
      />
      <RefusalNotes notes={notes} />
    </div>
  );
}
