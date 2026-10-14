"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { PageHeading } from "@/components/shared/PageHeading";
import { PageTab } from "@/components/shared/PageTab";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { Toast, type ToastVariant } from "@/components/shared/Toast";
import { ApiError, apiFetch } from "@/lib/api";
import type { ExecutiveSociety } from "./MySocieties";
import { StatusPanel } from "./StatusPanel";

// GET /societies/{societyId}/applications (H18CBANANA-11)
export type PendingApplication = {
  applicationId: string;
  displayName: string;
  appliedAt: string;
};

type Decision = "approve" | "reject";

type Decided = PendingApplication & { decision: Decision; expiresAt?: string };

type Load =
  | { state: "loading" }
  | { state: "error"; status: number }
  | { state: "ready"; societyName: string; applications: PendingApplication[] };

type Notice = { variant: ToastVariant; message: string };

// "2 Oct 2026", as on the storyboards
const dateFormat = new Intl.DateTimeFormat("en-AU", {
  day: "numeric",
  month: "short",
  year: "numeric",
  timeZone: "Australia/Sydney",
});
const formatDate = (value: string | Date) => dateFormat.format(new Date(value));

// Matches MEMBERSHIP_TERM in MembershipReviewService
const MEMBERSHIP_TERM_DAYS = 365;

/**
 * Storyboard 5: a society's executives approve or reject its pending membership applications,
 * seeing only each applicant's display name and application date.
 */
export function ApplicationsReview({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [decided, setDecided] = useState<Decided[]>([]);
  const [notice, setNotice] = useState<Notice>();
  const [problem, setProblem] = useState<string>();
  const [deciding, setDeciding] = useState<string>();
  const dismissNotice = useCallback(() => setNotice(undefined), []);
  // What an approval made now would expire on, for the confirm dialog
  const [expiry] = useState(() =>
    formatDate(
      new Date(Date.now() + MEMBERSHIP_TERM_DAYS * 24 * 60 * 60 * 1000),
    ),
  );
  const applicationsPath = `/societies/${encodeURIComponent(societyId)}/applications`;

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      apiFetch(applicationsPath).then(
        (r) => r.json() as Promise<PendingApplication[]>,
      ),
      apiFetch("/executive/societies").then(
        (r) => r.json() as Promise<ExecutiveSociety[]>,
      ),
    ])
      .then(([applications, societies]) => {
        if (cancelled) return;
        const society = societies.find((s) => s.societyId === societyId);
        setLoad({
          state: "ready",
          societyName: society?.name ?? "Your society",
          applications,
        });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({
            state: "error",
            status: error instanceof ApiError ? error.status : 0,
          });
      });
    return () => {
      cancelled = true;
    };
  }, [applicationsPath, societyId]);

  // Takes a decided application out of the pending table
  const remove = (applicationId: string) =>
    setLoad((current) =>
      current.state === "ready"
        ? {
            ...current,
            applications: current.applications.filter(
              (a) => a.applicationId !== applicationId,
            ),
          }
        : current,
    );

  async function decide(application: PendingApplication, decision: Decision) {
    setDeciding(application.applicationId);
    setProblem(undefined);
    try {
      const response = await apiFetch(
        `${applicationsPath}/${application.applicationId}/${decision}`,
        {
          method: "POST",
        },
      );
      remove(application.applicationId);
      if (decision === "approve") {
        const { expiresAt } = (await response.json()) as { expiresAt: string };
        setDecided((list) => [
          { ...application, decision, expiresAt },
          ...list,
        ]);
        setNotice({
          variant: "success",
          message: `${application.displayName} approved · membership Active until ${formatDate(expiresAt)}`,
        });
      } else {
        setDecided((list) => [{ ...application, decision }, ...list]);
        setNotice({
          variant: "error",
          message: `${application.displayName} rejected · status Rejected`,
        });
      }
    } catch (error) {
      if (
        error instanceof ApiError &&
        (error.status === 404 || error.status === 409)
      ) {
        // Another executive got to it first
        remove(application.applicationId);
        setProblem(
          `${application.displayName}'s application was already decided by another executive.`,
        );
      } else {
        setProblem(`Unable to ${decision} this application. Try again.`);
      }
    } finally {
      setDeciding(undefined);
    }
  }

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading applications</span>
      </div>
    );
  }

  if (load.state === "error") {
    if (load.status === 403) {
      return (
        <StatusPanel
          icon="error"
          title="Access denied (403)"
          action={<Button href="/my-society">Back to my society</Button>}
        >
          You are not an executive of this society. Nothing was changed.
        </StatusPanel>
      );
    }
    if (load.status === 401) {
      return (
        <StatusPanel
          icon="warning"
          title="Sign in required"
          action={<Button href="/">Sign in</Button>}
        >
          Sign in with your student credential to review applications.
        </StatusPanel>
      );
    }
    return (
      <StatusPanel icon="error" title="We couldn't load the applications">
        Refresh the page to try again.
      </StatusPanel>
    );
  }

  return (
    <div className="flex flex-col gap-8">
      {notice !== undefined && (
        <Toast variant={notice.variant} onDismiss={dismissNotice}>
          {notice.message}
        </Toast>
      )}
      <PageHeading title={load.societyName} subtitle="Manage your society" />
      <div className="flex items-end border-b border-border-grey">
        <PageTab selected count={load.applications.length}>
          Applications
        </PageTab>
      </div>
      {problem !== undefined && (
        <AlertBanner variant="warning" title={problem} />
      )}
      {load.applications.length === 0 ? (
        <StatusPanel icon="info" title="No pending applications">
          New applications to join your society will show up here.
        </StatusPanel>
      ) : (
        <Table
          columns={[
            { header: "Applicant", className: "w-2/5" },
            { header: "Applied" },
            { header: "Actions" },
          ]}
          rows={load.applications.map((application) => ({
            id: application.applicationId,
            cells: [
              application.displayName,
              formatDate(application.appliedAt),
              <div key="actions" className="flex gap-3">
                <DecisionDialog
                  application={application}
                  decision="approve"
                  expiry={expiry}
                  disabled={deciding !== undefined}
                  onConfirm={decide}
                />
                <DecisionDialog
                  application={application}
                  decision="reject"
                  expiry={expiry}
                  disabled={deciding !== undefined}
                  onConfirm={decide}
                />
              </div>,
            ],
          }))}
        />
      )}
      {decided.length > 0 && (
        <ul className="flex flex-col gap-2" aria-label="Decided just now">
          {decided.map((application) => (
            <li
              key={application.applicationId}
              className="flex max-w-xl items-center justify-between gap-4 rounded-md border border-border-grey px-4 py-3 text-body"
            >
              <span>{application.displayName}</span>
              <span className="flex items-center gap-4">
                <span className="text-secondary-text">
                  {formatDate(application.appliedAt)}
                </span>
                {application.decision === "approve" ? (
                  <StatusBadge variant="active">
                    Active until{" "}
                    {formatDate(application.expiresAt ?? new Date())}
                  </StatusBadge>
                ) : (
                  <StatusBadge variant="rejected">Rejected</StatusBadge>
                )}
              </span>
            </li>
          ))}
        </ul>
      )}
    </div>
  );
}

function DecisionDialog({
  application,
  decision,
  expiry,
  disabled,
  onConfirm,
}: {
  application: PendingApplication;
  decision: Decision;
  expiry: string;
  disabled: boolean;
  onConfirm: (application: PendingApplication, decision: Decision) => void;
}) {
  const approve = decision === "approve";
  const label = approve ? "Approve" : "Reject";
  return (
    <Dialog
      trigger={
        <Button
          variant={approve ? "primary" : "destructive"}
          disabled={disabled}
          aria-label={`${label} ${application.displayName}`}
        >
          {label}
        </Button>
      }
      title={`${label} ${application.displayName}?`}
      description={
        approve
          ? `Their membership becomes Active with an expiry of ${expiry}.`
          : "Their application is set to Rejected. They'll see this on their dashboard."
      }
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <DialogClose asChild>
            <Button
              variant={approve ? "primary" : "destructive"}
              onClick={() => onConfirm(application, decision)}
            >
              {label}
            </Button>
          </DialogClose>
        </>
      }
    />
  );
}
