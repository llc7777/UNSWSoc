"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { apiFetch } from "@/lib/api";
import type { MembershipStatus, MyMembershipResponse } from "@/lib/types";
import { ExpiryReminder } from "./ExpiryReminder";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; memberships: MyMembershipResponse[] };

const STATUS_BADGE = {
  ACTIVE: "active",
  EXPIRED: "expired",
  REVOKED: "revoked",
} as const satisfies Record<MembershipStatus, string>;

/** The signed-in student's memberships with their current status (H18CBANANA-52). */
export function MyMemberships() {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  // Read the clock once, not on every render
  const [now] = useState(() => Date.now());

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/memberships")
      .then((response) => response.json() as Promise<MyMembershipResponse[]>)
      .then((memberships) => {
        if (!cancelled) setLoad({ state: "ready", memberships });
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 className="text-title-3">My memberships</h2>
        <p className="text-subheadline text-secondary-text">
          Societies you belong to, and when each membership ends.
        </p>
      </div>
      <Memberships load={load} now={now} />
    </section>
  );
}

function Memberships({ load, now }: { load: Load; now: number }) {
  if (load.state === "loading") {
    return (
      <div className="flex justify-center rounded-lg bg-grey-background py-8">
        <StatusIcon variant="loading" className="size-10" />
        <span className="sr-only">Loading your memberships</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <AlertBanner
        variant="error"
        title="We couldn't load your memberships. Refresh the page to try again."
      />
    );
  }

  if (load.memberships.length === 0) {
    return (
      <p className="rounded-lg bg-grey-background p-6 text-callout text-secondary-text">
        You aren&apos;t a member of any society yet.
      </p>
    );
  }

  const rows = load.memberships.map((membership) => ({
    id: membership.societyId,
    cells: [
      membership.societyName,
      membership.expiresAt === null
        ? "No expiry"
        : formatDate(membership.expiresAt),
      <StatusBadge key="status" variant={STATUS_BADGE[membership.status]} />,
    ],
  }));

  return (
    <>
      {load.memberships
        .filter((membership) => membership.status === "REVOKED")
        .map((membership) => (
          <AlertBanner
            key={membership.societyId}
            variant="error"
            title={`Your ${membership.societyName} membership was revoked${
              membership.revokedAt === null
                ? ""
                : ` on ${formatDate(membership.revokedAt)}`
            }.`}
          >
            Your credential for this society no longer works. Contact the
            society&apos;s executives if you think this is a mistake.
          </AlertBanner>
        ))}
      <ExpiryReminder memberships={load.memberships} now={now} />
      <Table
        columns={[
          { header: "Society", className: "w-1/2" },
          { header: "Expires" },
          { header: "Status" },
        ]}
        rows={rows}
      />
    </>
  );
}

function formatDate(iso: string) {
  return new Date(iso).toLocaleDateString("en-AU", {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "Australia/Sydney",
  });
}
