"use client";

import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { formatSydneyDate } from "@/lib/dates";
import type { MembershipStatus } from "@/lib/types";
import { type MembershipsLoad, useMyMemberships } from "@/lib/useMyMemberships";
import { ExpiryReminder } from "./ExpiryReminder";

const STATUS_BADGE = {
  ACTIVE: "active",
  EXPIRED: "expired",
  REVOKED: "revoked",
} as const satisfies Record<MembershipStatus, string>;

/** The signed-in student's memberships with their current status (H18CBANANA-52). */
export function MyMemberships() {
  // Reloads on focus and at expiry; now moves with each load (H18CBANANA-67)
  const { load, now, reload } = useMyMemberships();

  return (
    <section className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 className="text-title-3">My memberships</h2>
        <p className="text-subheadline text-secondary-text">
          Societies you belong to, and when each membership ends.
        </p>
      </div>
      <Memberships load={load} now={now} onRetry={reload} />
    </section>
  );
}

function Memberships({
  load,
  now,
  onRetry,
}: {
  load: MembershipsLoad;
  now: number;
  onRetry: () => void;
}) {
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
      <AlertBanner variant="error" title="We couldn't load your memberships.">
        <Button variant="outline" onClick={onRetry}>
          Try again
        </Button>
      </AlertBanner>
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
        : formatSydneyDate(membership.expiresAt),
      <StatusBadge key="status" variant={STATUS_BADGE[membership.status]} />,
      membership.status === "ACTIVE" && membership.expiresAt !== null ? (
        <Button
          key="renewal"
          variant="outline"
          href={`/memberships/${encodeURIComponent(membership.societyId)}/renew`}
        >
          Renewal options
        </Button>
      ) : (
        "—"
      ),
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
                : ` on ${formatSydneyDate(membership.revokedAt)}`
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
          { header: "Renewal" },
        ]}
        rows={rows}
      />
    </>
  );
}
