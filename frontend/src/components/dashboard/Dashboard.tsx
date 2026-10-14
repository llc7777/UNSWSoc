"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { apiFetch } from "@/lib/api";
import { useAuth } from "@/lib/auth";
import type { ApplicationResponse, ApplicationStatus } from "@/lib/types";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; applications: ApplicationResponse[] };

const STATUS_BADGE = {
  PENDING: "pending",
  APPROVED: "approved",
  REJECTED: "rejected",
} as const satisfies Record<ApplicationStatus, string>;

/** Landing page after sign-in (H18CBANANA-4). Stories add their own sections here. */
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

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        {/* The sign-in profile has no name claim, so there is no name to greet */}
        <PageHeading
          title="Welcome back"
          subtitle="Signed in with your verified UNSW student credential."
        />
        <StatusBadge variant="verified">Verified current student</StatusBadge>
      </div>

      <div className="grid items-start gap-8 md:grid-cols-[minmax(0,1fr)_minmax(0,18rem)]">
        <Applications load={load} />

        <div className="flex flex-col gap-4">
          <TextTile title="Quick actions">
            Find a society to join, or ask to start a new one.
          </TextTile>
          <div className="flex flex-wrap gap-2">
            <Button href="/societies">Browse societies</Button>
            <Button variant="secondary" href="/societies/request">
              Request a new society
            </Button>
          </div>
          <TextTile>
            Session: you will be signed out after 30 minutes of inactivity.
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

  return (
    <section className="flex flex-col gap-3">
      <h2 className="text-title-3">Your applications</h2>
      {load.applications.map((application) => (
        <DetailRow
          key={application.id}
          label={application.societyName}
          value={<StatusBadge variant={STATUS_BADGE[application.status]} />}
        />
      ))}
    </section>
  );
}