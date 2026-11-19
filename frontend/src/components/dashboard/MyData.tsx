"use client";

import { useEffect, useRef, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { apiJson } from "@/lib/api";
import { isRoleName, roleNameLabel } from "@/lib/auth";
import { formatSydneyDate } from "@/lib/dates";
import {
  type MyDataResponse,
  RECORD_DETAILS,
  isMyDataResponse,
  knownRecords,
} from "@/lib/my-data";

type Load =
  | { state: "loading" }
  | { state: "error" }
  // stale: the last refresh failed, so what is shown may be out of date
  | { state: "ready"; data: MyDataResponse; stale: boolean };

const ACCOUNT_STATUSES: Record<string, string> = {
  ACTIVE: "Active",
  SUSPENDED: "Suspended",
};

function roleLabel(role: MyDataResponse["roles"][number]) {
  const name = isRoleName(role.role) ? roleNameLabel(role.role) : role.role;
  const where = role.societyName ? `, ${role.societyName}` : "";
  const title = role.title ? ` (${role.title})` : "";
  return `${name}${where}${title}`;
}

/** What the portal stores about the signed-in student, read from the database each time. */
export function MyData() {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  // Bumped to load again: on retry, and when the student comes back to the tab
  const [attempt, setAttempt] = useState(0);
  // Returning to the tab fires both focus and visibilitychange; one load is enough
  const loading = useRef(false);

  useEffect(() => {
    let cancelled = false;
    loading.current = true;
    apiJson("/me/data", isMyDataResponse)
      .then((data) => {
        if (!cancelled) setLoad({ state: "ready", data, stale: false });
      })
      .catch(() => {
        // A failed refresh keeps what is shown, marked as possibly out of date
        if (!cancelled)
          setLoad((shown) =>
            shown.state === "ready"
              ? { ...shown, stale: true }
              : { state: "error" },
          );
      })
      .finally(() => {
        if (!cancelled) loading.current = false;
      });
    return () => {
      cancelled = true;
    };
  }, [attempt]);

  useEffect(() => {
    function refreshWhenVisible() {
      if (document.visibilityState !== "visible" || loading.current) return;
      loading.current = true;
      setAttempt((count) => count + 1);
    }
    window.addEventListener("focus", refreshWhenVisible);
    document.addEventListener("visibilitychange", refreshWhenVisible);
    return () => {
      window.removeEventListener("focus", refreshWhenVisible);
      document.removeEventListener("visibilitychange", refreshWhenVisible);
    };
  }, []);

  function retry() {
    // Keep showing the last counts while trying again
    setLoad((shown) =>
      shown.state === "ready" ? shown : { state: "loading" },
    );
    setAttempt((count) => count + 1);
  }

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
      <MyDataBody load={load} onRetry={retry} />
    </section>
  );
}

function MyDataBody({ load, onRetry }: { load: Load; onRetry: () => void }) {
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
      <div className="flex flex-col items-start gap-3">
        <AlertBanner
          variant="error"
          title="We couldn't load the data we store about you."
        />
        <Button variant="outline" onClick={onRetry}>
          Try again
        </Button>
      </div>
    );
  }

  const { account, roles, records } = load.data;
  return (
    <>
      {load.stale && (
        <div className="flex flex-col items-start gap-3">
          <AlertBanner
            variant="warning"
            title="We couldn't refresh this, so it may be out of date."
          />
          <Button variant="outline" onClick={onRetry}>
            Try again
          </Button>
        </div>
      )}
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
        rows={knownRecords(records).map((record) => ({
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
