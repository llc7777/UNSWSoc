"use client";

import { useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { TextField } from "@/components/shared/InputField";
import { RadioOption } from "@/components/shared/RadioOption";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { ApiError, apiFetch } from "@/lib/api";

// Same names as SimulatedOutcome in the backend
const OUTCOMES = [
  { value: "VALID", label: "Valid credential" },
  { value: "EXPIRED", label: "Expired credential" },
  { value: "REVOKED", label: "Revoked credential" },
  { value: "TAMPERED", label: "Tampered credential" },
  { value: "NOT_ENROLLED", label: "Not currently enrolled" },
  { value: "UNTRUSTED_ISSUER", label: "Issued by an untrusted issuer" },
  { value: "TIMED_OUT", label: "Wallet never answers (request times out)" },
  { value: "SERVICE_OUTAGE", label: "EDU_VC is unavailable" },
] as const;

type Outcome = (typeof OUTCOMES)[number]["value"];

const ZID = /^z\d{7}$/;

function errorMessage(error: unknown) {
  if (error instanceof ApiError && error.status === 404) {
    return "This request doesn't exist or has already finished. Start signing in again.";
  }
  if (error instanceof ApiError && error.status === 409) {
    return "This request has already been answered or has expired. Start signing in again.";
  }
  if (error instanceof ApiError && error.status === 400) {
    return "Enter a zID like z1234567.";
  }
  return "Something went wrong sending the answer. Please try again.";
}

/**
 * Test mode only (H18CBANANA-3): stands in for the student's wallet, so a credential request can be
 * answered with any outcome. The sign-in screen picks up the answer on its next poll.
 */
export function SimulatedWallet({ requestId }: { requestId: string }) {
  const [outcome, setOutcome] = useState<Outcome>("VALID");
  const [studentId, setStudentId] = useState("");
  const [zidError, setZidError] = useState<string>();
  const [sendError, setSendError] = useState<string>();
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);

  async function share(event: FormEvent) {
    event.preventDefault();
    const zid = studentId.trim().toLowerCase();
    if (outcome === "VALID" && !ZID.test(zid)) {
      setZidError("Enter a zID like z1234567.");
      return;
    }
    setZidError(undefined);
    setSendError(undefined);
    setSending(true);
    try {
      await apiFetch(`/simulated-wallet/${encodeURIComponent(requestId)}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(
          outcome === "VALID" ? { outcome, studentId: zid } : { outcome },
        ),
      });
      setSent(true);
    } catch (error) {
      setSendError(errorMessage(error));
    } finally {
      setSending(false);
    }
  }

  if (sent) {
    return (
      <div className="flex flex-col items-center gap-3 rounded-lg bg-grey-background px-8 py-12 text-center">
        <StatusIcon variant="success" className="size-14" />
        <h2 className="text-title-3">Answer sent</h2>
        <p className="text-body text-secondary-text">
          Go back to the sign-in screen. It updates by itself within a few
          seconds.
        </p>
      </div>
    );
  }

  return (
    <form onSubmit={share} className="flex flex-col gap-6">
      <fieldset className="flex flex-col gap-2">
        <legend className="mb-2 text-body-emphasised">
          What should the wallet answer?
        </legend>
        {OUTCOMES.map((option) => (
          <RadioOption
            key={option.value}
            name="outcome"
            value={option.value}
            checked={outcome === option.value}
            onChange={() => setOutcome(option.value)}
          >
            {option.label}
          </RadioOption>
        ))}
      </fieldset>
      {outcome === "VALID" && (
        <TextField
          label="Student ID (zID)"
          placeholder="z1234567"
          helper="Shared with UNSWSoc as the student's ID."
          error={zidError}
          value={studentId}
          onChange={(event) => setStudentId(event.target.value)}
          autoComplete="off"
        />
      )}
      {sendError !== undefined && (
        <AlertBanner variant="error" title={sendError} />
      )}
      <Button type="submit" size="large" disabled={sending}>
        Share with UNSWSoc
      </Button>
    </form>
  );
}
