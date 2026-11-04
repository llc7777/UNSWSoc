"use client";

import { useEffect, useState } from "react";
import { Button } from "@/components/shared/Button";
import { ApiError, apiFetch } from "@/lib/api";
import type { VoteResultsResponse } from "@/lib/types";

type Results =
  | { state: "loading" }
  | { state: "not-ready" }
  | { state: "error" }
  | { state: "ready"; results: VoteResultsResponse };

function share(votes: number, total: number) {
  return total === 0 ? 0 : Math.round((votes / total) * 100);
}

/** H18CBANANA-28: the totals for a closed vote. Never shows who chose what. */
export function VoteResults({
  societyId,
  voteId,
}: {
  societyId: string;
  voteId: string;
}) {
  const [results, setResults] = useState<Results>({ state: "loading" });
  const [attempt, setAttempt] = useState(0);

  useEffect(() => {
    let cancelled = false;
    apiFetch(
      `/societies/${encodeURIComponent(societyId)}/votes/${encodeURIComponent(voteId)}/results`,
    )
      .then((response) => response.json() as Promise<VoteResultsResponse>)
      .then((found) => {
        if (!cancelled) setResults({ state: "ready", results: found });
      })
      .catch((failure: unknown) => {
        if (cancelled) return;
        // The page can think a vote has closed a moment before the backend does
        setResults(
          failure instanceof ApiError && failure.status === 409
            ? { state: "not-ready" }
            : { state: "error" },
        );
      });
    return () => {
      cancelled = true;
    };
  }, [societyId, voteId, attempt]);

  function retry() {
    setResults({ state: "loading" });
    setAttempt((count) => count + 1);
  }

  if (results.state === "loading") return null;

  if (results.state !== "ready") {
    return (
      <div className="flex flex-wrap items-center gap-3">
        <p className="text-footnote text-secondary-text">
          {results.state === "not-ready"
            ? "Results will appear once the vote has closed."
            : "We couldn't load the results."}
        </p>
        <Button variant="outline" onClick={retry}>
          Try again
        </Button>
      </div>
    );
  }

  const { totalBallots, eligibleVoters, turnout, options } = results.results;
  const members = eligibleVoters === 1 ? "member" : "members";

  return (
    <section aria-label="Results" className="flex flex-col gap-2">
      <p className="text-footnote text-secondary-text">
        {`${totalBallots} of ${eligibleVoters} eligible ${members} voted (${Math.round(turnout * 100)}% turnout)`}
      </p>
      <ul className="flex flex-col gap-2">
        {options.map((option) => {
          const percent = share(option.votes, totalBallots);
          return (
            <li key={option.optionId} className="flex flex-col gap-1">
              <div className="flex justify-between gap-2 text-callout">
                <span>{option.label}</span>
                <span>
                  {option.votes} ({percent}%)
                </span>
              </div>
              <div
                aria-hidden
                className="h-2 w-full rounded-full bg-grey-background"
              >
                <div
                  className="h-2 rounded-full bg-blue-status"
                  style={{ width: `${percent}%` }}
                />
              </div>
            </li>
          );
        })}
      </ul>
    </section>
  );
}
