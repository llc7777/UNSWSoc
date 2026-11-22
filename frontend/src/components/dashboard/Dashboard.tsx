"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { TextTile } from "@/components/shared/TextTile";
import { apiFetch } from "@/lib/api";
import { formatSydneyDate } from "@/lib/dates";
import { useAuth } from "@/lib/auth";
import { idleMinutes, minutesLabel } from "@/lib/session";
import type { ApplicationResponse, ApplicationStatus } from "@/lib/types";
import { MyEvents } from "@/components/events/MyEvents";
import { ExecutiveEventLinks } from "./ExecutiveEventLinks";
import { MyData } from "./MyData";
import { MyMemberships } from "./MyMemberships";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; applications: ApplicationResponse[] };

const STATUS_BADGE = {
  PENDING: "pending",
  APPROVED: "approved",
  REJECTED: "rejected",
} as const satisfies Record<ApplicationStatus, string>;

/** Landing page after sign-in.
 **/
export function Dashboard() {
  const { me } = useAuth();
  const [load, setLoad] = useState<Load>({ state: "loading" });

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/applications")
      .then((response) => response.json() as Promise<ApplicationResponse[]>)
      .then((applications) => {
        if (!cancelled) setLoad({ state: "ready", applications });
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  if (me === null) {
    return null;
  }

  // The real limit from the backend. A backend that does not send it used the 30 minute default.
  const sessionMinutes = idleMinutes(me.sessionTimeoutSeconds) ?? 30;

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageHeading
          title="Welcome back"
          subtitle="Signed in with your verified UNSW student credential."
        />
        <StatusBadge variant="verified">Verified current student</StatusBadge>
      </div>

      <div className="grid items-start gap-8 md:grid-cols-[minmax(0,1fr)_minmax(0,18rem)]">
        <div className="flex flex-col gap-8">
          <MyMemberships />
          <MyEvents />
          <Applications load={load} />
          <MyData />
        </div>

        <div className="flex flex-col gap-4">
          <TextTile title="Quick actions">
            Find a society to join, or ask to start a new one.
          </TextTile>
          <div className="flex flex-wrap gap-2">
            <Button variant="outline" href="/membership-credentials">
              Membership credentials
            </Button>
            <Button variant="secondary" href="/societies/request">
              Request a new society
            </Button>
            {me.roles.includes("EXECUTIVE") && <ExecutiveEventLinks />}
          </div>
          <TextTile>
            Session: you will be signed out after {minutesLabel(sessionMinutes)}{" "}
            of inactivity.
          </TextTile>
        </div>
      </div>
    </>
  );
}

function Applications({ load }: { load: Load }) {
  if (load.state === "loading") {
    return (
      <div className="flex justify-center rounded-lg bg-grey-background py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your applications</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <AlertBanner
        variant="error"
        title="We couldn't load your applications. Refresh the page to try again."
      />
    );
  }

  if (load.applications.length === 0) {
    return (
      <section className="flex flex-col items-center gap-4 rounded-lg bg-grey-background p-12 text-center">
        <StatusIcon variant="info" className="size-14" />
        <h2 className="text-title-3">No applications yet</h2>
        <p className="text-callout text-secondary-text">
          Browse societies and apply to join. Your applications will appear
          here.
        </p>
        <Button href="/societies">Browse societies</Button>
      </section>
    );
  }

  const rows = [...load.applications]
    .sort((a, b) => b.appliedAt.localeCompare(a.appliedAt))
    .map((application) => ({
      id: application.id,
      cells: [
        application.societyName,
        formatSydneyDate(application.appliedAt),
        <StatusBadge key="status" variant={STATUS_BADGE[application.status]} />,
      ],
    }));

  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 className="text-title-3">My applications</h2>
        <p className="text-subheadline text-secondary-text">
          The status of every society application you have made.
        </p>
      </div>
      <Table
        columns={[
          { header: "Society", className: "w-1/2" },
          { header: "Applied" },
          { header: "Status" },
        ]}
        rows={rows}
      />
    </section>
  );
}
