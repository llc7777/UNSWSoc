"use client";

import { useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { TextField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { RadioOption } from "@/components/shared/RadioOption";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { ApiError, apiFetch } from "@/lib/api";

// The results on Storyboard 2, in its order. Values are SimulatedOutcome in the backend.
const RESULTS = [
  { value: "VALID", label: "Valid credential" },
  { value: "EXPIRED", label: "Fails validity/freshness check" },
  { value: "REVOKED", label: "Fails status check" },
  { value: "UNTRUSTED_ISSUER", label: "Invalid · untrusted issuer" },
  { value: "SERVICE_OUTAGE", label: "EDU_VC unreachable or error" },
] as const;

type Result = (typeof RESULTS)[number]["value"];

function validStudentIdentifier(value: string) {
  if (value.length < 1 || value.length > 128 || value.trim() !== value)
    return false;
  for (const character of value) {
    const point = character.codePointAt(0)!;
    if (point <= 0x1f || point === 0x7f || (point >= 0xd800 && point <= 0xdfff))
      return false;
  }
  return true;
}

function sendError(error: unknown) {
  if (error instanceof ApiError && error.status === 404) {
    return "This request has already finished. Start again from the sign-in page.";
  }
  if (error instanceof ApiError && error.status === 409) {
    return "This request has expired or was already answered. Start again from the sign-in page.";
  }
  return "Unable to send the result. Try again.";
}

/** Test mode (H18CBANANA-3): answers the sign-in request with the chosen EDU_VC result. */
export function SimulatedWallet({ requestId }: { requestId: string }) {
  const [result, setResult] = useState<Result>("VALID");
  const [studentId, setStudentId] = useState("");
  const [fieldError, setFieldError] = useState<string>();
  const [error, setError] = useState<string>();
  const [sending, setSending] = useState(false);
  const [sent, setSent] = useState(false);

  async function start(event: FormEvent) {
    event.preventDefault();
    if (result === "VALID" && !validStudentIdentifier(studentId)) {
      setFieldError(
        "Enter 1 to 128 characters without surrounding whitespace or control characters.",
      );
      return;
    }
    setFieldError(undefined);
    setError(undefined);
    setSending(true);
    try {
      await apiFetch(`/simulated-wallet/${encodeURIComponent(requestId)}`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(
          result === "VALID"
            ? { outcome: result, studentId }
            : { outcome: result },
        ),
      });
      setSent(true);
    } catch (failure) {
      setError(sendError(failure));
    } finally {
      setSending(false);
    }
  }

  if (sent) {
    return (
      <div className="mx-auto flex w-full max-w-lg flex-col items-center gap-4 rounded-lg bg-grey-background px-6 py-10 text-center sm:px-8 sm:py-12">
        <StatusIcon variant="success" className="size-16" />
        <h1 className="text-title-3">Result sent</h1>
        <p className="text-subheadline text-secondary-text">
          Go back to the sign-in page to continue.
        </p>
      </div>
    );
  }

  return (
    <form onSubmit={start} className="flex flex-col gap-8">
      <PageHeading
        title="Simulate EDU_VC result"
        subtitle="Choose which result the EDU_VC client returns."
      />
      <div className="flex max-w-sm flex-col gap-4">
        <fieldset className="flex flex-col gap-2">
          <legend className="sr-only">Result</legend>
          {RESULTS.map((option) => (
            <RadioOption
              key={option.value}
              name="result"
              value={option.value}
              checked={result === option.value}
              onChange={() => setResult(option.value)}
            >
              {option.label}
            </RadioOption>
          ))}
        </fieldset>
        {result === "VALID" && (
          <TextField
            label="Student identifier"
            placeholder="z1234567 or an opaque credential identifier"
            helper="Use the exact identifier. Case is preserved."
            maxLength={128}
            error={fieldError}
            value={studentId}
            onChange={(event) => setStudentId(event.target.value)}
            autoComplete="off"
          />
        )}
        {error !== undefined && <AlertBanner variant="error" title={error} />}
        <Button type="submit" disabled={sending} className="self-start">
          Start simulated sign-in
        </Button>
      </div>
    </form>
  );
}
