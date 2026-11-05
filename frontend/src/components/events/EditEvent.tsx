"use client";

import { useEffect, useState } from "react";
import { StatusPanel } from "@/components/applications/StatusPanel";
import { Button } from "@/components/shared/Button";
import { Dialog } from "@/components/shared/Dialog";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { useNow } from "@/components/votes/VoteBadge";
import { ApiError, apiFetch } from "@/lib/api";
import type { EventRequest, EventResponse } from "@/lib/types";
import { isChangeable } from "./EventBadge";
import { EventForm } from "./EventForm";
import { LoadProblem } from "./LoadProblem";
import {
  eventsPath,
  manageEventsHref,
  useSocietyEvents,
} from "./useSocietyEvents";

function saveProblem(error: unknown) {
  if (error instanceof ApiError && error.code === "SOCIETY_SUSPENDED")
    return "This society is suspended, so its events are paused until an admin reactivates it.";
  if (error instanceof ApiError && error.code === "EVENT_HAS_NON_MEMBERS")
    return "Some registered students aren't active members, so this event can't be made members only. Keep it open to all students.";
  if (error instanceof ApiError && error.status === 403)
    return "You are not an executive of this society. Nothing was changed.";
  if (error instanceof ApiError && error.status === 409)
    return "This event has started or was cancelled, so it can't be changed any more.";
  if (error instanceof ApiError && error.status === 404)
    return "This event no longer exists.";
  if (error instanceof ApiError && error.status === 400)
    return "The changes weren't saved. Check that it starts in the future and the capacity isn't below the number registered.";
  return "The changes weren't saved. Try again.";
}

/**
 * an executive edits an event that hasn't started or been cancelled. Registered students
 * see the new details, and that it changed.
 */
export function EditEvent({
  societyId,
  eventId,
}: {
  societyId: string;
  eventId: string;
}) {
  const [load, setLoad] = useSocietyEvents(societyId);
  const [saved, setSaved] = useState<EventResponse>();
  const now = useNow();
  const eventsHref = manageEventsHref(societyId);

  // Next keeps recently visited pages alive (cacheComponents), state and all. Leaving the page closes the
  // "Changes saved" dialog, so coming back to edit again doesn't show it straight away.
  useEffect(() => () => setSaved(undefined), []);

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading the event</span>
      </div>
    );
  }
  if (load.state === "error") return <LoadProblem status={load.status} />;

  const back = { href: eventsHref, label: load.societyName };
  const event = load.events.find((found) => found.eventId === eventId);

  // Once saved, the dialog shows over the form even though the saved copy is the one that counts
  if (
    saved === undefined &&
    (event === undefined || !isChangeable(event, now))
  ) {
    return (
      <>
        <PageHeading title="Edit event" back={back} />
        <StatusPanel
          icon="info"
          title={
            event === undefined
              ? "Event not found"
              : "This event can't be changed"
          }
          action={<Button href={eventsHref}>Back to events</Button>}
        >
          {event === undefined
            ? "It isn't one of this society's events."
            : "It has started or was cancelled."}
        </StatusPanel>
      </>
    );
  }

  async function save(body: EventRequest) {
    try {
      const response = await apiFetch(
        `${eventsPath(societyId)}/${encodeURIComponent(eventId)}`,
        {
          method: "PUT",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        },
      );
      const updated = (await response.json()) as EventResponse;
      // The saved version replaces the loaded one, so closing the dialog doesn't bring back the old details
      setLoad((current) =>
        current.state === "ready"
          ? {
              ...current,
              events: current.events.map((e) =>
                e.eventId === updated.eventId ? updated : e,
              ),
            }
          : current,
      );
      setSaved(updated);
      return undefined;
    } catch (error) {
      return saveProblem(error);
    }
  }

  return (
    <>
      <PageHeading
        title="Edit event"
        subtitle="Registered students see the new details."
        back={back}
      />
      <EventForm
        // A newer saved version (here or from another executive) starts the form again from it
        key={(saved ?? event)?.changedAt ?? "unchanged"}
        event={saved ?? event}
        label="Edit event"
        submitLabel="Save changes"
        busyLabel="Saving…"
        onSubmit={save}
      />
      <Dialog
        open={saved !== undefined}
        onOpenChange={(open) => {
          if (!open) setSaved(undefined);
        }}
        title="Changes saved"
        description={
          saved === undefined
            ? undefined
            : `${saved.title} is updated on the ${load.societyName} page.`
        }
        actions={<Button href={eventsHref}>Back to events</Button>}
      />
    </>
  );
}
