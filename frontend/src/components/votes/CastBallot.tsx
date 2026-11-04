"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { RadioOption } from "@/components/shared/RadioOption";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { ApiError, apiFetch } from "@/lib/api";
import { formatSydneyDate } from "@/lib/dates";
import type { MyBallotResponse, VoteResponse } from "@/lib/types";
import { VotingProofStep } from "./VotingProofStep";

type Ballot =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; voted: boolean };

function castErrorMessage(error: unknown, vote: VoteResponse) {
  if (!(error instanceof ApiError)) {
    return "We couldn't record your vote. Try again.";
  }
  switch (error.code) {
    case "JOINED_AFTER_CUTOFF":
      return `Only members who joined by ${formatSydneyDate(vote.eligibilityCutoff)} can vote in this one.`;
    case "MEMBERSHIP_EXPIRED":
      return "Your membership has expired, so you can't vote in this one.";
    case "MEMBERSHIP_REVOKED":
      return "Your membership has been revoked, so you can't vote in this society.";
    case "MEMBERSHIP_NOT_STARTED":
      return "Your membership hasn't started yet. You can vote once it has.";
    case "NOT_A_MEMBER":
      return "Only members of this society can vote.";
    case "SOCIETY_SUSPENDED":
      return "This society is suspended, so voting is paused.";
    case "VOTE_NOT_OPEN":
      return "This vote isn't open any more.";
    case "ALREADY_VOTED":
      return "You've already voted in this one.";
  }
  if (error.status === 428) {
    return "Your membership check ran out before you confirmed. Show your credential again.";
  }
  if (error.status === 400) {
    return "That option isn't available any more. Refresh the page and try again.";
  }
  return "We couldn't record your vote. Try again.";
}

/** H18CBANANA-27: choose one option, show your membership credential, then cast a single ballot. */
export function CastBallot({
  societyId,
  vote,
}: {
  societyId: string;
  vote: VoteResponse;
}) {
  const path = `/societies/${encodeURIComponent(societyId)}/votes/${encodeURIComponent(vote.voteId)}`;
  const [ballot, setBallot] = useState<Ballot>({ state: "loading" });
  const [attempt, setAttempt] = useState(0);
  const [choice, setChoice] = useState<string>();
  const [proving, setProving] = useState(false);
  // The backend still holds the proof after a failed save, so a retry skips the wallet
  const [proofReady, setProofReady] = useState(false);
  const [confirming, setConfirming] = useState(false);
  const [casting, setCasting] = useState(false);
  const [error, setError] = useState<string>();

  useEffect(() => {
    let cancelled = false;
    apiFetch(`${path}/ballot`)
      .then((response) => response.json() as Promise<MyBallotResponse>)
      .then((mine) => {
        if (!cancelled) setBallot({ state: "ready", voted: mine.voted });
      })
      .catch(() => {
        // Unknown, not "hasn't voted": the ballot waits until we know
        if (!cancelled) setBallot({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, [path, attempt]);

  const recheck = useCallback(() => {
    setBallot({ state: "loading" });
    setAttempt((count) => count + 1);
  }, []);

  const proved = useCallback(() => {
    setProving(false);
    setProofReady(true);
    setConfirming(true);
  }, []);

  const proofFailed = useCallback(
    (failure: unknown) => {
      setProving(false);
      setError(castErrorMessage(failure, vote));
      // Already voted somewhere else: show that instead of the ballot
      if (failure instanceof ApiError && failure.code === "ALREADY_VOTED")
        recheck();
    },
    [vote, recheck],
  );

  async function cast() {
    if (choice === undefined) return;
    setCasting(true);
    setError(undefined);
    try {
      await apiFetch(`${path}/ballots`, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ optionId: choice }),
      });
      setBallot({ state: "ready", voted: true });
    } catch (failure) {
      setError(castErrorMessage(failure, vote));
      if (failure instanceof ApiError && failure.status === 428)
        setProofReady(false);
      // Another tab may have voted first: check again so the page shows what really happened
      if (failure instanceof ApiError && failure.code === "ALREADY_VOTED")
        recheck();
    } finally {
      setCasting(false);
      setConfirming(false);
    }
  }

  if (ballot.state === "loading") {
    return null;
  }

  if (ballot.state === "error") {
    return (
      <div className="flex flex-wrap items-center gap-3">
        <p className="text-footnote text-secondary-text">
          We couldn&apos;t check whether you&apos;ve voted.
        </p>
        <Button variant="outline" onClick={recheck}>
          Try again
        </Button>
      </div>
    );
  }

  if (ballot.voted) {
    return <StatusBadge variant="approved">You&apos;ve voted</StatusBadge>;
  }

  const chosen = vote.options.find((option) => option.optionId === choice);

  return (
    <div className="flex flex-col items-start gap-2">
      <fieldset className="flex w-full flex-col gap-2">
        <legend className="sr-only">Your choice for {vote.title}</legend>
        {vote.options.map((option) => (
          <RadioOption
            key={option.optionId}
            name={`ballot-${vote.voteId}`}
            value={option.optionId}
            checked={choice === option.optionId}
            onChange={() => setChoice(option.optionId)}
          >
            {option.label}
          </RadioOption>
        ))}
      </fieldset>
      <p className="text-footnote text-secondary-text">
        Members who joined by {formatSydneyDate(vote.eligibilityCutoff)} can
        vote. One vote each, and it can&apos;t be changed.
      </p>
      {error !== undefined && <AlertBanner variant="error" title={error} />}
      {proving ? (
        <VotingProofStep
          societyId={societyId}
          voteId={vote.voteId}
          onVerified={proved}
          onFailed={proofFailed}
          onCancel={() => setProving(false)}
        />
      ) : (
        <Button
          onClick={() => {
            setError(undefined);
            if (proofReady) setConfirming(true);
            else setProving(true);
          }}
          disabled={choice === undefined || casting}
        >
          Cast vote
        </Button>
      )}
      <Dialog
        open={confirming}
        onOpenChange={setConfirming}
        title="Cast your vote?"
        description={`You're voting for ${chosen?.label ?? ""} in "${vote.title}". You can't change it afterwards.`}
        actions={
          <>
            <DialogClose asChild>
              <Button variant="outline">Cancel</Button>
            </DialogClose>
            <Button onClick={cast} disabled={casting}>
              {casting ? "Casting..." : "Confirm vote"}
            </Button>
          </>
        }
      />
    </div>
  );
}
