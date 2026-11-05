"use client";

import { useEffect, useState } from "react";
import { TextTile } from "@/components/shared/TextTile";
import { apiFetch } from "@/lib/api";
import type { VoteResponse } from "@/lib/types";
import { CastBallot } from "./CastBallot";
import { VoteBadge, formatDateTime, useNow } from "./VoteBadge";
import { VoteResults } from "./VoteResults";

/**
 * H18CBANANA-26: the society's votes on its page, for its members. Anyone else gets a 403 from the
 * backend and sees nothing here. Open votes take a ballot (H18CBANANA-27).
 * Closed votes show their results (H18CBANANA-28).
 */
export function MemberVotes({ societyId }: { societyId: string }) {
  const [votes, setVotes] = useState<VoteResponse[]>([]);
  const now = useNow();

  useEffect(() => {
    let cancelled = false;
    apiFetch(`/societies/${encodeURIComponent(societyId)}/votes`)
      .then((response) => response.json() as Promise<VoteResponse[]>)
      .then((all) => {
        if (!cancelled) setVotes(all.filter((v) => v.status !== "CANCELLED"));
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [societyId]);

  if (votes.length === 0) return null;

  return (
    <TextTile title="Votes">
      <ul className="flex flex-col gap-4">
        {votes.map((vote) => (
          <li key={vote.voteId} className="flex flex-col gap-1">
            <div className="flex flex-wrap items-center justify-between gap-2">
              <span className="text-body-emphasised">{vote.title}</span>
              <VoteBadge vote={vote} now={now} />
            </div>
            <p className="text-footnote text-secondary-text">
              {formatDateTime(vote.opensAt)} to {formatDateTime(vote.closesAt)}{" "}
              · {vote.options.map((o) => o.label).join(", ")}
            </p>
            {vote.status === "OPEN" &&
              now >= Date.parse(vote.opensAt) &&
              now < Date.parse(vote.closesAt) && (
                <CastBallot societyId={societyId} vote={vote} />
              )}
            {(vote.status === "CLOSED" ||
              (vote.status === "OPEN" && now >= Date.parse(vote.closesAt))) && (
              <VoteResults societyId={societyId} voteId={vote.voteId} />
            )}
          </li>
        ))}
      </ul>
    </TextTile>
  );
}
