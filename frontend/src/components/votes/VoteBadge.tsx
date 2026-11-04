"use client";

import { useEffect, useState } from "react";
import { StatusBadge } from "@/components/shared/StatusBadge";
import type { VoteResponse } from "@/lib/types";

const dateTimeFormat = new Intl.DateTimeFormat("en-AU", {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "numeric",
  minute: "2-digit",
  timeZone: "Australia/Sydney",
});

/** The current time, refreshed every `everyMs` so badges move from Upcoming to Open to Closed by themselves. */
export function useNow(everyMs = 30_000) {
  const [now, setNow] = useState(() => Date.now());
  useEffect(() => {
    const timer = setInterval(() => setNow(Date.now()), everyMs);
    return () => clearInterval(timer);
  }, [everyMs]);
  return now;
}

export const formatDateTime = (value: string) =>
  dateTimeFormat.format(new Date(value));

// The backend stores OPEN for every live vote, so upcoming and closed come from the times
export function VoteBadge({ vote, now }: { vote: VoteResponse; now: number }) {
  if (vote.status === "CANCELLED")
    return <StatusBadge variant="neutral">Cancelled</StatusBadge>;
  if (now < Date.parse(vote.opensAt))
    return <StatusBadge variant="info">Upcoming</StatusBadge>;
  if (now < Date.parse(vote.closesAt))
    return <StatusBadge variant="active">Open</StatusBadge>;
  return <StatusBadge variant="neutral">Closed</StatusBadge>;
}
