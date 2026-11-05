"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { TextTile } from "@/components/shared/TextTile";
import { formatDateTime, useNow } from "@/components/votes/VoteBadge";
import { apiFetch } from "@/lib/api";
import type { EventResponse } from "@/lib/types";
import { ELIGIBILITY_LABEL, EventBadge } from "./EventBadge";
import { eventsPath } from "./useSocietyEvents";

/**
 * H18CBANANA-21: the society's upcoming events on its page, for every student, each linking to the event's
 * page to register (H18CBANANA-22). A cancelled event stays listed until it would have ended, so nobody
 * turns up to it.
 */
export function SocietyEventList({ societyId }: { societyId: string }) {
  const [events, setEvents] = useState<EventResponse[]>();
  const now = useNow();

  useEffect(() => {
    let cancelled = false;
    apiFetch(eventsPath(societyId))
      .then((response) => response.json() as Promise<EventResponse[]>)
      .then((all) => {
        if (!cancelled) setEvents(all);
      })
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, [societyId]);

  // Nothing until it loads, and nothing at all if it can't
  if (events === undefined) return null;
  const upcoming = events.filter((event) => now < Date.parse(event.endsAt));

  return (
    <TextTile title="Events">
      {upcoming.length === 0 ? (
        <p className="text-secondary-text">No upcoming events.</p>
      ) : (
        <ul className="flex flex-col gap-4">
          {upcoming.map((event) => (
            <li key={event.eventId} className="flex flex-col gap-1">
              <div className="flex flex-wrap items-center justify-between gap-2">
                <Link
                  href={`/societies/${encodeURIComponent(societyId)}/events/${encodeURIComponent(event.eventId)}`}
                  className="text-body-emphasised underline focus-ring"
                >
                  {event.title}
                </Link>
                <EventBadge event={event} now={now} />
              </div>
              <p className="text-footnote text-secondary-text">
                {formatDateTime(event.startsAt)} · {event.location} ·{" "}
                {ELIGIBILITY_LABEL[event.eligibility]}
              </p>
            </li>
          ))}
        </ul>
      )}
    </TextTile>
  );
}
