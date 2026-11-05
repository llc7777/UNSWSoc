"use client";

import { useEffect, useState } from "react";
import { StatusPanel } from "@/components/applications/StatusPanel";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { TextTile } from "@/components/shared/TextTile";
import { ApiError, apiFetch } from "@/lib/api";
import { formatEventShortDay, formatEventTime } from "@/lib/dates";
import type { AttendanceExportResponse } from "@/lib/types";
import { LoadProblem } from "./LoadProblem";
import { eventsPath, manageEventsHref } from "./useSocietyEvents";

type Load =
  | { state: "loading" }
  | { state: "error"; status: number; code?: string }
  | { state: "ready"; data: AttendanceExportResponse };

/**
 * After an event, an executive checks who was verified at the door and downloads the list for an Arc grant
 * application. The spreadsheet holds only the fields Arc requires, each row marked credential-verified, and the total.
 */
export function AttendanceExport({
  societyId,
  eventId,
}: {
  societyId: string;
  eventId: string;
}) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [downloading, setDownloading] = useState(false);
  const [problem, setProblem] = useState<string>();
  const exportPath = `${eventsPath(societyId)}/${encodeURIComponent(eventId)}/attendance/export`;

  useEffect(() => {
    let cancelled = false;
    apiFetch(exportPath)
      .then((response) => response.json() as Promise<AttendanceExportResponse>)
      .then((data) => {
        if (!cancelled) setLoad({ state: "ready", data });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({
            state: "error",
            status: error instanceof ApiError ? error.status : 0,
            code: error instanceof ApiError ? error.code : undefined,
          });
      });
    return () => {
      cancelled = true;
    };
  }, [exportPath]);

  async function download(data: AttendanceExportResponse) {
    setDownloading(true);
    setProblem(undefined);
    try {
      const response = await apiFetch(`${exportPath}.xlsx`);
      const url = URL.createObjectURL(await response.blob());
      const link = document.createElement("a");
      link.href = url;
      link.download = `${data.eventSlug}-attendance.xlsx`;
      document.body.append(link);
      link.click();
      link.remove();
      URL.revokeObjectURL(url);
    } catch {
      setProblem("The spreadsheet wasn't downloaded. Try again.");
    } finally {
      setDownloading(false);
    }
  }

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading attendance</span>
      </div>
    );
  }

  if (load.state === "error") {
    if (load.code === "EVENT_CANCELLED") {
      return (
        <>
          <PageHeading
            title="Attendance export"
            back={{ href: manageEventsHref(societyId), label: "Events" }}
          />
          <StatusPanel
            icon="info"
            title="This event was cancelled"
            action={
              <Button href={manageEventsHref(societyId)}>Back to events</Button>
            }
          >
            A cancelled event never ran, so it has no attendance to export.
          </StatusPanel>
        </>
      );
    }
    if (load.code === "EVENT_NOT_ENDED") {
      return (
        <>
          <PageHeading
            title="Attendance export"
            back={{ href: manageEventsHref(societyId), label: "Events" }}
          />
          <StatusPanel
            icon="info"
            title="This event hasn't ended yet"
            action={
              <Button href={manageEventsHref(societyId)}>Back to events</Button>
            }
          >
            Attendance can be exported once the event is over, so the list is
            final.
          </StatusPanel>
        </>
      );
    }
    if (load.status === 404) {
      return (
        <StatusPanel
          icon="info"
          title="Event not found"
          action={
            <Button href={manageEventsHref(societyId)}>Back to events</Button>
          }
        >
          It isn&apos;t one of this society&apos;s events.
        </StatusPanel>
      );
    }
    return <LoadProblem status={load.status} />;
  }

  const { data } = load;

  return (
    <div className="flex flex-col gap-8">
      <PageHeading
        title="Attendance export"
        subtitle={`${data.eventTitle} · ended ${formatEventShortDay(data.endsAt)}, ${formatEventTime(data.endsAt)}`}
        back={{
          href: `/societies/${encodeURIComponent(societyId)}/events/${encodeURIComponent(data.eventId)}`,
          label: data.eventTitle,
        }}
      />
      {data.attendees.length === 0 ? (
        <StatusPanel icon="info" title="No verified check-ins">
          Nobody checked in to this event with a credential. The spreadsheet
          will still show a total of 0.
        </StatusPanel>
      ) : (
        <Table
          className="max-w-4xl"
          columns={[
            { header: "Attendee", className: "w-1/2" },
            { header: "Checked in" },
            { header: "Verification" },
          ]}
          rows={data.attendees.map((attendee, index) => ({
            id: `${attendee.checkedInAt}-${index}`,
            cells: [
              attendee.displayName,
              <span key="time" className="whitespace-nowrap">
                {formatEventTime(attendee.checkedInAt)}
              </span>,
              <StatusBadge key="verified" variant="approved">
                Credential-verified
              </StatusBadge>,
            ],
          }))}
        />
      )}
      <div className="flex flex-wrap items-center gap-4">
        <Button onClick={() => void download(data)} disabled={downloading}>
          {downloading ? "Exporting…" : "Export spreadsheet (.xlsx)"}
        </Button>
        <TextTile>
          Total verified attendees: {data.total}. Only the fields Arc requires
          are exported.
        </TextTile>
      </div>
      {problem !== undefined && <AlertBanner variant="error" title={problem} />}
    </div>
  );
}
