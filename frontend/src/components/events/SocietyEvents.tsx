"use client";

import { useState } from "react";
import { StatusPanel } from "@/components/applications/StatusPanel";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { PageTab } from "@/components/shared/PageTab";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { formatDateTime, useNow } from "@/components/votes/VoteBadge";
import type { EventResponse } from "@/lib/types";
import { ELIGIBILITY_LABEL, EventBadge } from "./EventBadge";
import { LoadProblem } from "./LoadProblem";
import { manageEventsHref, useSocietyEvents } from "./useSocietyEvents";

type Tab = "active" | "history";

// Active: not cancelled and not over yet, so upcoming or happening now
const isActive = (event: EventResponse, now: number) =>
  event.status !== "CANCELLED" && now < Date.parse(event.endsAt);

const soonestFirst = (a: EventResponse, b: EventResponse) =>
  a.startsAt.localeCompare(b.startsAt);

const latestFirst = (a: EventResponse, b: EventResponse) =>
  b.startsAt.localeCompare(a.startsAt);

/**
 * H18CBANANA-21: a society's executives see its events. Active lists what is coming up or on now; History
 * keeps ended and cancelled events to look back on when planning the next one.
 */
export function SocietyEvents({ societyId }: { societyId: string }) {
  const [load] = useSocietyEvents(societyId);
  const [tab, setTab] = useState<Tab>("active");
  const now = useNow();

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
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageHeading
          title={load.societyName}
          subtitle="Events for your members and students"
          back={{
            href: `/my-society/${encodeURIComponent(societyId)}/applications`,
            label: "Applications and members",
          }}
        />
        <Button href={`${manageEventsHref(societyId)}/new`}>
          Create event
        </Button>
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
              ],
            }))}
          />
        )}
      </div>
    </div>
  );
}
