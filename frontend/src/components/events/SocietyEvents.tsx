"use client";

import { useCallback, useState } from "react";
import { StatusPanel } from "@/components/applications/StatusPanel";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { PageHeading } from "@/components/shared/PageHeading";
import { PageTab } from "@/components/shared/PageTab";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { Toast, type ToastVariant } from "@/components/shared/Toast";
import { formatDateTime, useNow } from "@/components/votes/VoteBadge";
import { ApiError, apiFetch } from "@/lib/api";
import type { EventResponse } from "@/lib/types";
import { ELIGIBILITY_LABEL, EventBadge, isChangeable } from "./EventBadge";
import { LoadProblem } from "./LoadProblem";
import {
  eventsPath,
  manageEventsHref,
  useSocietyEvents,
} from "./useSocietyEvents";

type Tab = "active" | "history";

// Active: not cancelled and not over yet, so upcoming or happening now
const isActive = (event: EventResponse, now: number) =>
  event.status !== "CANCELLED" && now < Date.parse(event.endsAt);

const soonestFirst = (a: EventResponse, b: EventResponse) =>
  a.startsAt.localeCompare(b.startsAt);

const latestFirst = (a: EventResponse, b: EventResponse) =>
  b.startsAt.localeCompare(a.startsAt);

type Notice = { variant: ToastVariant; message: string };

const registeredStudents = (count: number) =>
  count === 1 ? "The 1 registered student" : `The ${count} registered students`;

function cancelProblem(error: unknown) {
  if (error instanceof ApiError && error.code === "SOCIETY_SUSPENDED")
    return "This society is suspended, so its events are paused until an admin reactivates it.";
  if (error instanceof ApiError && error.status === 409)
    return "This event has already started, so it can't be cancelled.";
  if (error instanceof ApiError && error.status === 403)
    return "You are not an executive of this society. Nothing was changed.";
  return "The event wasn't cancelled. Try again.";
}

/**
 * H18CBANANA-21: a society's executives see its events. Active lists what is coming up or on now; History
 * keeps ended and cancelled events to look back on when planning the next one.
 */
export function SocietyEvents({ societyId }: { societyId: string }) {
  const [load, setLoad] = useSocietyEvents(societyId);
  const [tab, setTab] = useState<Tab>("active");
  const [confirming, setConfirming] = useState<EventResponse>();
  const [cancelling, setCancelling] = useState(false);
  const [notice, setNotice] = useState<Notice>();
  const dismissNotice = useCallback(() => setNotice(undefined), []);
  const now = useNow();
  const base = manageEventsHref(societyId);

  async function cancelEvent(event: EventResponse) {
    setCancelling(true);
    try {
      const response = await apiFetch(
        `${eventsPath(societyId)}/${encodeURIComponent(event.eventId)}/cancel`,
        { method: "POST" },
      );
      const cancelled = (await response.json()) as EventResponse;
      setLoad((current) =>
        current.state === "ready"
          ? {
              ...current,
              events: current.events.map((e) =>
                e.eventId === cancelled.eventId ? cancelled : e,
              ),
            }
          : current,
      );
      setNotice({
        variant: "success",
        message: `"${event.title}" cancelled. It's now under History.`,
      });
    } catch (error) {
      setNotice({ variant: "error", message: cancelProblem(error) });
    } finally {
      setCancelling(false);
      setConfirming(undefined);
    }
  }

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your society&apos;s events</span>
      </div>
    );
  }
  if (load.state === "error") return <LoadProblem status={load.status} />;

  const active = load.events
    .filter((event) => isActive(event, now))
    .sort(soonestFirst);
  const history = load.events
    .filter((event) => !isActive(event, now))
    .sort(latestFirst);
  const shown = tab === "active" ? active : history;

  return (
    <div className="flex flex-col gap-10">
      {notice !== undefined && (
        <Toast variant={notice.variant} onDismiss={dismissNotice}>
          {notice.message}
        </Toast>
      )}
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageHeading
          title={load.societyName}
          subtitle="Events for your members and students"
          back={{
            href: `/my-society/${encodeURIComponent(societyId)}/applications`,
            label: "Applications and members",
          }}
        />
        <Button href={`${base}/new`}>Create event</Button>
      </div>
      <div className="flex flex-col gap-8">
        <div className="flex max-w-6xl items-end border-b border-border-grey">
          <PageTab
            selected={tab === "active"}
            count={active.length}
            onClick={() => setTab("active")}
          >
            Active
          </PageTab>
          <PageTab
            selected={tab === "history"}
            count={history.length}
            onClick={() => setTab("history")}
          >
            History
          </PageTab>
        </div>
        {shown.length === 0 ? (
          tab === "active" ? (
            <StatusPanel icon="info" title="No active events">
              Events you create show up here and on the society page.
            </StatusPanel>
          ) : (
            <StatusPanel icon="info" title="No past events yet">
              Events that have ended or were cancelled are kept here.
            </StatusPanel>
          )
        ) : (
          <Table
            className="max-w-6xl"
            columns={[
              { header: "Event", className: "w-1/4" },
              { header: "Starts" },
              { header: "Ends" },
              { header: "Location" },
              { header: "Places" },
              { header: "Eligibility" },
              { header: "Status" },
              { header: "Actions" },
            ]}
            rows={shown.map((event) => ({
              id: event.eventId,
              cells: [
                event.title,
                <span key="starts" className="whitespace-nowrap">
                  {formatDateTime(event.startsAt)}
                </span>,
                <span key="ends" className="whitespace-nowrap">
                  {formatDateTime(event.endsAt)}
                </span>,
                event.location,
                `${event.registeredCount} / ${event.capacity}`,
                ELIGIBILITY_LABEL[event.eligibility],
                <EventBadge key="status" event={event} now={now} />,
                ...(tab === "active"
                  ? [
                      isChangeable(event, now) ? (
                        <div key="actions" className="flex gap-2">
                          <Button
                            variant="secondary"
                            aria-label={`Edit ${event.title}`}
                            href={`${base}/${encodeURIComponent(event.eventId)}/edit`}
                          >
                            Edit
                          </Button>
                          <Button
                            variant="destructive"
                            aria-label={`Cancel ${event.title}`}
                            onClick={() => setConfirming(event)}
                          >
                            Cancel
                          </Button>
                        </div>
                      ) : (
                        // Happening now: it has started, so it stays as it is
                        <span key="actions" className="text-secondary-text">
                          Started
                        </span>
                      ),
                    ]
                  : [
                      event.status === "CANCELLED" ? (
                        // A cancelled event never ran, so it has no attendance
                        <span key="actions" className="text-secondary-text">
                          —
                        </span>
                      ) : (
                        <Button
                          key="actions"
                          variant="outline"
                          aria-label={`Export attendance for ${event.title}`}
                          href={`${base}/${encodeURIComponent(event.eventId)}/attendance`}
                        >
                          Export attendance
                        </Button>
                      ),
                    ]),
              ],
            }))}
          />
        )}
      </div>

      <Dialog
        open={confirming !== undefined}
        onOpenChange={(open) => {
          if (!open && !cancelling) setConfirming(undefined);
        }}
        title={`Cancel ${confirming?.title ?? "event"}?`}
        description={
          confirming !== undefined && confirming.registeredCount > 0
            ? `${registeredStudents(confirming.registeredCount)} will see it as cancelled. This can't be undone.`
            : "It will show as cancelled on the society page. This can't be undone."
        }
        actions={
          <>
            <DialogClose asChild>
              <Button variant="outline" disabled={cancelling}>
                Keep event
              </Button>
            </DialogClose>
            <Button
              variant="destructive"
              disabled={cancelling}
              onClick={() => {
                if (confirming !== undefined) void cancelEvent(confirming);
              }}
            >
              {cancelling ? "Cancelling…" : "Cancel event"}
            </Button>
          </>
        }
      />
    </div>
  );
}
