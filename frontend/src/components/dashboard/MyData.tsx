"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { DetailRow } from "@/components/shared/DetailRow";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { apiJson } from "@/lib/api";
import { formatSydneyDate } from "@/lib/dates";
import {
  type MyDataResponse,
  RECORD_DETAILS,
  isMyDataResponse,
} from "@/lib/my-data";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; data: MyDataResponse };

const ACCOUNT_STATUSES: Record<string, string> = {
  ACTIVE: "Active",
  SUSPENDED: "Suspended",
};

const ROLE_NAMES: Record<string, string> = {
  STUDENT: "Student",
  EXECUTIVE: "Executive",
  ADMIN: "Portal administrator",
};

function roleLabel(role: MyDataResponse["roles"][number]) {
  const name = ROLE_NAMES[role.role] ?? role.role;
  const where = role.societyName ? `, ${role.societyName}` : "";
  const title = role.title ? ` (${role.title})` : "";
  return `${name}${where}${title}`;
}

/** What the portal stores about the signed-in student, read from the database each time. */
export function MyData() {
  const [load, setLoad] = useState<Load>({ state: "loading" });

  useEffect(() => {
    let cancelled = false;
    apiJson("/me/data", isMyDataResponse)
      .then((data) => {
        if (!cancelled) setLoad({ state: "ready", data });
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <section aria-labelledby="my-data-heading" className="flex flex-col gap-3">
      <div className="flex flex-col gap-1">
        <h2 id="my-data-heading" className="text-title-3">
          Data we store about you
        </h2>
        <p className="text-subheadline text-secondary-text">
          Records the portal keeps about you as a student and member.
        </p>
      </div>
      <MyDataBody load={load} />
    </section>
  );
}

function MyDataBody({ load }: { load: Load }) {
  if (load.state === "loading") {
    return (
      <div className="flex justify-center rounded-lg bg-grey-background py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading the data we store about you</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <AlertBanner
        variant="error"
        title="We couldn't load the data we store about you. Refresh the page to try again."
      />
    );
  }

  const { account, roles, records } = load.data;
  return (
    <>
      <div className="flex flex-col gap-2">
        <DetailRow label="Display name" value={account.displayName} />
        <DetailRow
          label="Student identifier (from your credential)"
          value={account.studentIdentifier ?? "Not stored"}
        />
        <DetailRow label="Email" value={account.email ?? "Not collected"} />
        <DetailRow
          label="Account status"
          value={ACCOUNT_STATUSES[account.status] ?? account.status}
        />
        <DetailRow
          label="Account created"
          value={formatSydneyDate(account.createdAt)}
        />
        <DetailRow
          label="Roles"
          value={roles.length === 0 ? "None" : roles.map(roleLabel).join("; ")}
        />
      </div>
      <Table
        columns={[
          { header: "Records", className: "w-1/3" },
          { header: "Count" },
          { header: "What is kept" },
        ]}
        rows={records.map((record) => ({
          id: record.kind,
          cells: [
            RECORD_DETAILS[record.kind].label,
            record.count,
            RECORD_DETAILS[record.kind].kept,
          ],
        }))}
      />
      <p className="text-footnote text-secondary-text">
        Not counted here: reviews, approvals and revocations you made as an
        executive or admin, and the background jobs that issue your membership
        credentials.
      </p>
      <AlertBanner variant="info" title="Never stored">
        Your raw credential, wallet presentations (SD-JWTs), how you voted, and
        any credential details not listed above.
      </AlertBanner>
    </>
  );
}
