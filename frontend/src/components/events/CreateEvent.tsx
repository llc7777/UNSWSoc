"use client";

import { useEffect, useState } from "react";
import { Button } from "@/components/shared/Button";
import { Dialog } from "@/components/shared/Dialog";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { ApiError, apiFetch } from "@/lib/api";
import type {
  EventRequest,
  EventResponse,
  ExecutiveSocietyResponse,
} from "@/lib/types";
import { EventForm } from "./EventForm";
import { LoadProblem } from "./LoadProblem";
import { eventsPath, manageEventsHref } from "./useSocietyEvents";

type Society =
  | { state: "loading" }
  | { state: "error"; status: number }
  | { state: "ready"; name: string };

function saveProblem(error: unknown) {
  if (error instanceof ApiError && error.code === "SOCIETY_SUSPENDED")
    return "This society is suspended, so its events are paused until an admin reactivates it.";
  if (error instanceof ApiError && error.status === 403)
    return "You are not an executive of this society. Nothing was changed.";
  if (error instanceof ApiError && error.status === 400)
    return "The event wasn't created. Check that it starts in the future and ends after it starts.";
  return "The event wasn't created. Try again.";
}

/**
 * H18CBANANA-21: an executive creates an event with a title, start and end time, location, capacity and
 * eligibility. Once saved it appears on the society page. Only this society's executives get the form:
 * anyone else sees access denied, and the backend refuses them too.
 */
export function CreateEvent({ societyId }: { societyId: string }) {
  const [society, setSociety] = useState<Society>({ state: "loading" });
  const [created, setCreated] = useState<EventResponse>();
  // A new key gives an empty form after each event is created
  const [formKey, setFormKey] = useState(0);

  // Next keeps recently visited pages alive (cacheComponents). Leaving the page closes the
  // "Event created" dialog, so coming back to create another doesn't show it straight away.
  useEffect(() => () => setCreated(undefined), []);

  useEffect(() => {
    let cancelled = false;
    apiFetch("/executive/societies")
      .then((r) => r.json() as Promise<ExecutiveSocietyResponse[]>)
      .then((mine) => {
        if (cancelled) return;
        const found = mine.find((s) => s.societyId === societyId);
        setSociety(
          found === undefined
            ? { state: "error", status: 403 }
            : { state: "ready", name: found.name },
        );
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setSociety({
            state: "error",
            status: error instanceof ApiError ? error.status : 0,
          });
      });
    return () => {
      cancelled = true;
    };
  }, [societyId]);

  async function create(body: EventRequest) {
    try {
      const response = await apiFetch(eventsPath(societyId), {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      });
      setCreated((await response.json()) as EventResponse);
      setFormKey((key) => key + 1);
      return undefined;
    } catch (error) {
      return saveProblem(error);
    }
  }

  if (society.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your society</span>
      </div>
    );
  }
  if (society.state === "error") return <LoadProblem status={society.status} />;

  return (
    <>
      <PageHeading
        title="Create event"
        subtitle="Published events appear on the society page."
        back={{
          href: manageEventsHref(societyId),
          label: society.name,
        }}
      />

      <EventForm
        key={formKey}
        label="Create event"
        submitLabel="Create event"
        busyLabel="Creating…"
        onSubmit={create}
      />

      <Dialog
        open={created !== undefined}
        onOpenChange={(open) => {
          if (!open) setCreated(undefined);
        }}
        title="Event created"
        description={
          created === undefined
            ? undefined
            : `${created.title} now appears on the ${society.name} page.`
        }
        actions={
          <>
            <Button variant="outline" onClick={() => setCreated(undefined)}>
              Create another
            </Button>
            <Button href={`/societies/${encodeURIComponent(societyId)}`}>
              View society page
            </Button>
          </>
        }
      />
    </>
  );
}
