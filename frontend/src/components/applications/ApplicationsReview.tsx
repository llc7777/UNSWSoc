"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { ApiError, apiFetch } from "@/lib/api";

// GET /societies/{societyId}/applications (H18CBANANA-11)
export type PendingApplication = {
  applicationId: string;
  displayName: string;
  appliedAt: string;
};

type Decision = "approve" | "reject";

type Load =
  | { state: "loading" }
  | { state: "error"; message: string }
  | { state: "ready"; applications: PendingApplication[] };

type Notice = { variant: "success" | "warning" | "error"; title: string };

const appliedDate = new Intl.DateTimeFormat("en-AU", {
  day: "numeric",
  month: "short",
  year: "numeric",
  timeZone: "Australia/Sydney",
});

function loadErrorMessage(error: unknown) {
  if (error instanceof ApiError && error.status === 401) {
    return "Sign in to review applications.";
  }
  if (error instanceof ApiError && error.status === 403) {
    return "Only this society's executives can review its applications.";
  }
  return "We couldn't load the applications. Refresh the page to try again.";
}

/**
 * Lets a society's executives approve or reject its pending membership applications.
 * Only the applicant's display name and application date are shown.
 */
export function ApplicationsReview({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [notice, setNotice] = useState<Notice>();
  const [deciding, setDeciding] = useState<string>();
  const applicationsPath = `/societies/${encodeURIComponent(societyId)}/applications`;

  useEffect(() => {
    let cancelled = false;
    apiFetch(applicationsPath)
      .then((response) => response.json() as Promise<PendingApplication[]>)
      .then((applications) => {
        if (!cancelled) setLoad({ state: "ready", applications });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({ state: "error", message: loadErrorMessage(error) });
      });
    return () => {
      cancelled = true;
    };
  }, [applicationsPath]);

  // Drops a decided application from the list
  const remove = (applicationId: string) =>
    setLoad((current) =>
      current.state === "ready"
        ? {
            state: "ready",
            applications: current.applications.filter(
              (application) => application.applicationId !== applicationId,
            ),
          }
        : current,
    );

  async function decide(application: PendingApplication, decision: Decision) {
    setDeciding(application.applicationId);
    try {
      await apiFetch(
        `${applicationsPath}/${application.applicationId}/${decision}`,
        {
          method: "POST",
        },
      );
      remove(application.applicationId);
      setNotice({
        variant: "success",
        title: `${decision === "approve" ? "Approved" : "Rejected"} ${application.displayName}`,
      });
    } catch (error) {
      if (
        error instanceof ApiError &&
        (error.status === 404 || error.status === 409)
      ) {
        // Another executive got to it first
        remove(application.applicationId);
        setNotice({
          variant: "warning",
          title: `${application.displayName}'s application was already decided by another executive`,
        });
      } else {
        setNotice({
          variant: "error",
          title: `Couldn't ${decision} ${application.displayName}. Please try again.`,
        });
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
    return <AlertBanner variant="error" title={load.message} />;
  }

  return (
    <div className="flex flex-col gap-6">
      {notice !== undefined && (
        <AlertBanner variant={notice.variant} title={notice.title} />
      )}
      {load.applications.length === 0 ? (
        <div className="flex flex-col items-center gap-3 rounded-lg bg-grey-background px-8 py-12 text-center">
          <StatusIcon variant="info" className="size-14" />
          <h2 className="text-title-3">No pending applications</h2>
          <p className="text-body text-secondary-text">
            New applications to join your society will show up here.
          </p>
        </div>
      ) : (
        <Table
          columns={[
            { header: "Applicant", className: "w-2/5" },
            { header: "Applied" },
            { header: "Decision", className: "text-right" },
          ]}
          rows={load.applications.map((application) => ({
            id: application.applicationId,
            cells: [
              application.displayName,
              appliedDate.format(new Date(application.appliedAt)),
              <div key="decision" className="flex justify-end gap-3">
                <DecisionDialog
                  application={application}
                  decision="reject"
                  disabled={deciding !== undefined}
                  onConfirm={decide}
                />
                <DecisionDialog
                  application={application}
                  decision="approve"
                  disabled={deciding !== undefined}
                  onConfirm={decide}
                />
              </div>,
            ],
          }))}
        />
      )}
    </div>
  );
}

function DecisionDialog({
  application,
  decision,
  disabled,
  onConfirm,
}: {
  application: PendingApplication;
  decision: Decision;
  disabled: boolean;
  onConfirm: (application: PendingApplication, decision: Decision) => void;
}) {
  const approve = decision === "approve";
  const label = approve ? "Approve" : "Reject";
  return (
    <Dialog
      trigger={
        <Button
          variant={approve ? "primary" : "outline"}
          disabled={disabled}
          aria-label={`${label} ${application.displayName}`}
        >
          {label}
        </Button>
      }
      title={`${label} ${application.displayName}?`}
      description={
        approve
          ? "They become a member of your society for the next 12 months."
          : "They won't become a member. They can see the outcome on their dashboard."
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
