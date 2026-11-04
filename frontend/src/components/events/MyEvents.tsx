"use client";

import { useEffect, useState } from "react";
import Link from "next/link";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { apiFetch } from "@/lib/api";
import {
  formatEventDay,
  formatEventShortDay,
  formatEventTime,
} from "@/lib/dates";
import type { MyEventResponse } from "@/lib/types";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; events: MyEventResponse[] };

/** An edit made after the student registered is worth pointing out. An earlier one is old news. */
const updatedSinceRegistering = (event: MyEventResponse) =>
  event.status !== "CANCELLED" &&
  event.changedAt !== null &&
  Date.parse(event.changedAt) > Date.parse(event.registeredAt);

function RegistrationBadge({ event }: { event: MyEventResponse }) {
  if (event.status === "CANCELLED")
    return <StatusBadge variant="rejected">Cancelled</StatusBadge>;
  if (updatedSinceRegistering(event))
    return <StatusBadge variant="info">Updated</StatusBadge>;
  return <StatusBadge variant="approved">Registered</StatusBadge>;
}

/**
 * H18CBANANA-21: the events the student registered for (H18CBANANA-22), on their dashboard, so an
 * executive's edit or cancellation reaches them. Each change gets a banner above the table saying what the
 * event is now. Every student sees the section, with a way to find events when it's empty.
 */
export function MyEvents() {
  const [load, setLoad] = useState<Load>({ state: "loading" });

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

  const events = [...load.events].sort((a, b) =>
    a.startsAt.localeCompare(b.startsAt),
  );
  const changed = events.filter(
    (event) => event.status === "CANCELLED" || updatedSinceRegistering(event),
  );

  return (
    <section className="flex flex-col gap-4">
      <div className="flex flex-col gap-1">
        <h2 className="text-title-3">My events</h2>
        <p className="text-subheadline text-secondary-text">
          Your registrations and any changes to them.
        </p>
      </div>
      {changed.map((event) =>
        event.status === "CANCELLED" ? (
          <AlertBanner
            key={event.eventId}
            variant="error"
            title={`${event.title} was cancelled`}
          >
            {event.societyName} cancelled this event. Your registration has been
            removed.
          </AlertBanner>
        ) : (
          <AlertBanner
            key={event.eventId}
            variant="warning"
            title={`${event.title} has changed`}
          >
            Now {formatEventDay(event.startsAt)},{" "}
            {formatEventTime(event.startsAt)} at {event.location}. Updated by{" "}
            {event.societyName}.
          </AlertBanner>
        ),
      )}
      <Table
        columns={[
          { header: "Event", className: "w-1/2" },
          { header: "Date" },
          { header: "Status" },
        ]}
        rows={events.map((event) => ({
          id: event.eventId,
          cells: [
            <Link
              key="event"
              href={`/societies/${encodeURIComponent(event.societyId)}/events/${encodeURIComponent(event.eventId)}`}
              className="underline focus-ring"
            >
              {event.title}
            </Link>,
            <span key="date" className="whitespace-nowrap">
              {formatEventShortDay(event.startsAt)}
            </span>,
            <RegistrationBadge key="status" event={event} />,
          ],
        }))}
      />
    </section>
  );
}
