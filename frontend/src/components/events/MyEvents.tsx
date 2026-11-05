"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { Toast, type ToastVariant } from "@/components/shared/Toast";
import { useNow } from "@/components/votes/VoteBadge";
import { apiFetch } from "@/lib/api";
import {
  formatEventDay,
  formatEventShortDay,
  formatEventTime,
} from "@/lib/dates";
import type { MyEventResponse } from "@/lib/types";
import {
  CancelRegistrationDialog,
  cancelRegistration,
  cancelRegistrationProblem,
} from "./CancelRegistration";

type Notice = { variant: ToastVariant; message: string };

// The backend allows cancelling until the event starts; a cancelled event has nothing left to release
const canCancel = (event: MyEventResponse, now: number) =>
  event.status !== "CANCELLED" && now < Date.parse(event.startsAt);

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
 * The events the student registered for, on their dashboard, so an
 * executive's edit or cancellation reaches them. Each change gets a banner above the table saying what the
 * event is now. Every student sees the section, with a way to find events when it's empty.
 */
export function MyEvents() {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [notice, setNotice] = useState<Notice>();
  const dismissNotice = useCallback(() => setNotice(undefined), []);
  const [cancelling, setCancelling] = useState<MyEventResponse>();
  const [busy, setBusy] = useState(false);
  const now = useNow();

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/events")
      .then((response) => response.json() as Promise<MyEventResponse[]>)
      .then((events) => {
        if (cancelled) return;
        setLoad({ state: "ready", events });
        confirmRegistration(events);
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });

    // Only an id from the address, matched against the student's own registrations, so a link
    // can't make the toast claim a registration that doesn't exist
    function confirmRegistration(events: MyEventResponse[]) {
      const params = new URLSearchParams(window.location.search);
      const registered = params.get("registered");
      if (registered === null) return;
      const event = events.find((e) => e.eventId === registered);
      if (event !== undefined)
        setNotice({
          variant: "success",
          message: `Registered for ${event.title}`,
        });
      // A reload, or coming back later, shouldn't confirm it again
      params.delete("registered");
      const rest = params.toString();
      window.history.replaceState(
        null,
        "",
        window.location.pathname + (rest === "" ? "" : `?${rest}`),
      );
    }

    return () => {
      cancelled = true;
      // Next keeps the dashboard alive when the student leaves; the toast shouldn't be there on return
      setNotice(undefined);
    };
  }, []);

  async function confirmCancel(event: MyEventResponse) {
    setBusy(true);
    try {
      await cancelRegistration(event.societyId, event.eventId);
      setLoad((current) =>
        current.state === "ready"
          ? {
              ...current,
              events: current.events.filter((e) => e.eventId !== event.eventId),
            }
          : current,
      );
      setNotice({
        variant: "success",
        message: `Registration cancelled for ${event.title}`,
      });
    } catch (error) {
      setNotice({
        variant: "error",
        message: cancelRegistrationProblem(error),
      });
    } finally {
      setBusy(false);
      setCancelling(undefined);
    }
  }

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
      {notice !== undefined && (
        <Toast variant={notice.variant} onDismiss={dismissNotice}>
          {notice.message}
        </Toast>
      )}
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
          { header: "Actions" },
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
            canCancel(event, now) ? (
              <Button
                key="actions"
                variant="outline"
                aria-label={`Cancel registration for ${event.title}`}
                onClick={() => setCancelling(event)}
              >
                Cancel registration
              </Button>
            ) : (
              <span key="actions" className="text-secondary-text">
                —
              </span>
            ),
          ],
        }))}
      />
      <p className="text-footnote text-secondary-text">
        Cancelling releases your place.
      </p>
      <CancelRegistrationDialog
        title={cancelling?.title ?? "this event"}
        open={cancelling !== undefined}
        busy={busy}
        onConfirm={() => {
          if (cancelling !== undefined) void confirmCancel(cancelling);
        }}
        onClose={() => setCancelling(undefined)}
      />
    </section>
  );
}
