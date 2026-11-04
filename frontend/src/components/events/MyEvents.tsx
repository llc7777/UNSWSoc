"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { formatDateTime, useNow } from "@/components/votes/VoteBadge";
import { apiFetch } from "@/lib/api";
import type { MyEventResponse } from "@/lib/types";
import { EventBadge } from "./EventBadge";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; events: MyEventResponse[] };

/** An edit made after the student registered is worth pointing out. A cancellation has its own badge. */
const updatedSinceRegistering = (event: MyEventResponse) =>
  event.status !== "CANCELLED" &&
  event.changedAt !== null &&
  Date.parse(event.changedAt) > Date.parse(event.registeredAt);

/**
 * H18CBANANA-21: the events the student registered for (H18CBANANA-22), on their dashboard, so an
 * executive's edit or cancellation reaches them. Every student sees it, with a way to find events when empty.
 */
export function MyEvents() {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const now = useNow();

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/events")
      .then((response) => response.json() as Promise<MyEventResponse[]>)
      .then((events) => {
        if (!cancelled) setLoad({ state: "ready", events });
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  if (load.state === "loading") return null;
  if (load.state === "error") {
    return (
      <AlertBanner
        variant="error"
        title="We couldn't load your events. Refresh the page to try again."
      />
    );
  }
  if (load.events.length === 0) {
    return (
      <section className="flex flex-col items-center gap-4 rounded-lg bg-grey-background p-12 text-center">
        <StatusIcon variant="info" className="size-14" />
        <h2 className="text-title-3">No events registered yet</h2>
        <p className="text-callout text-secondary-text">
          Register for an event on a society&apos;s page. It will appear here,
          along with any changes the society makes.
        </p>
        <Button href="/societies">Browse societies</Button>
      </section>
    );
  }

  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 className="text-title-3">My events</h2>
        <p className="text-subheadline text-secondary-text">
          Events you registered for. Changes from the society show here.
        </p>
      </div>
      <Table
        columns={[
          { header: "Event", className: "w-2/5" },
          { header: "When" },
          { header: "Location" },
          { header: "Status" },
        ]}
        rows={[...load.events]
          .sort((a, b) => a.startsAt.localeCompare(b.startsAt))
          .map((event) => ({
            id: event.eventId,
            cells: [
              <div key="event" className="flex flex-col">
                <Link
                  href={`/societies/${encodeURIComponent(event.societyId)}/events/${encodeURIComponent(event.eventId)}`}
                  className="underline focus-ring"
                >
                  {event.title}
                </Link>
                <span className="text-footnote text-secondary-text">
                  {event.societyName}
                </span>
              </div>,
              <span key="when" className="whitespace-nowrap">
                {formatDateTime(event.startsAt)}
              </span>,
              event.location,
              <div key="status" className="flex flex-col items-start gap-1">
                <EventBadge event={event} now={now} />
                {updatedSinceRegistering(event) && event.changedAt !== null && (
                  <span className="text-footnote text-secondary-text">
                    Updated {formatDateTime(event.changedAt)}
                  </span>
                )}
              </div>,
            ],
          }))}
      />
    </section>
  );
}
