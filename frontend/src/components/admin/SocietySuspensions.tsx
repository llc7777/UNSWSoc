"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { TextAreaField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { Table } from "@/components/shared/Table";
import { ApiError, apiFetch } from "@/lib/api";
import type { SocietyResponse } from "@/lib/types";

type Outcome = { variant: "success" | "error"; title: string };

function actionError(error: unknown) {
  if (error instanceof ApiError && error.status === 409) {
    return "Someone already changed this society's status. Refresh to see it.";
  }
  if (error instanceof ApiError && error.status === 404) {
    return "This society no longer exists.";
  }
  return "Unable to save the change. Try again.";
}

async function loadManageable() {
  const response = await apiFetch("/admin/societies");
  return (await response.json()) as SocietyResponse[];
}

/** H18CBANANA-33: an admin suspends an approved society with a reason, or reactivates a suspended one. */
export function SocietySuspensions() {
  const [societies, setSocieties] = useState<SocietyResponse[]>();
  const [loadFailed, setLoadFailed] = useState(false);
  const [outcome, setOutcome] = useState<Outcome>();

  useEffect(() => {
    let cancelled = false;
    loadManageable()
      .then((found) => {
        if (!cancelled) {
          setSocieties(found);
        }
      })
      .catch(() => {
        if (!cancelled) {
          setLoadFailed(true);
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  async function change(
    society: SocietyResponse,
    action: "suspend" | "reactivate",
    reason?: string,
  ) {
    setOutcome(undefined);
    try {
      await apiFetch("/auth/csrf");
      await apiFetch(`/admin/societies/${society.id}/${action}`, {
        method: "POST",
        ...(action === "suspend" && {
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ reason }),
        }),
      });
      // The request succeeded, so the row follows what was sent rather than trusting the response body
      setSocieties((current) =>
        current?.map((item) =>
          item.id === society.id
            ? {
                ...item,
                status: action === "suspend" ? "SUSPENDED" : "APPROVED",
                suspensionReason: action === "suspend" ? (reason ?? null) : null,
              }
            : item,
        ),
      );
      setOutcome({
        variant: "success",
        title:
          action === "suspend"
            ? `${society.name} suspended`
            : `${society.name} reactivated`,
      });
    } catch (failure) {
      setOutcome({ variant: "error", title: actionError(failure) });
    }
  }

  return (
    <div className="flex flex-col gap-8">
      <PageHeading
        title="Active societies"
        subtitle="Suspend a society that breaks the rules, or reactivate a suspended one."
      />
      {outcome !== undefined && (
        <AlertBanner variant={outcome.variant} title={outcome.title} />
      )}
      {loadFailed && (
        <AlertBanner
          variant="error"
          title="Unable to load societies. Refresh to try again."
        />
      )}
      {societies !== undefined && societies.length === 0 && (
        <p className="text-subheadline text-secondary-text">
          Approved societies will appear here.
        </p>
      )}
      {societies !== undefined && societies.length > 0 && (
        <Table
          columns={[
            { header: "Society", className: "w-1/4" },
            { header: "Status" },
            { header: "Suspension reason", className: "w-2/5" },
            { header: "Action" },
          ]}
          rows={societies.map((society) => ({
            id: society.id,
            cells: [
              society.name,
              society.status === "SUSPENDED" ? (
                <StatusBadge key="status" variant="revoked">
                  Suspended
                </StatusBadge>
              ) : (
                <StatusBadge key="status" variant="approved" />
              ),
              society.suspensionReason ?? "",
              society.status === "SUSPENDED" ? (
                <ReactivateDialog
                  key="action"
                  society={society}
                  onReactivate={() => change(society, "reactivate")}
                />
              ) : (
                <SuspendDialog
                  key="action"
                  society={society}
                  onSuspend={(reason) => change(society, "suspend", reason)}
                />
              ),
            ],
          }))}
        />
      )}
    </div>
  );
}

function SuspendDialog({
  society,
  onSuspend,
}: {
  society: SocietyResponse;
  onSuspend: (reason: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string>();

  function confirm() {
    if (reason.trim() === "") {
      setError("Give the executives a reason.");
      return;
    }
    onSuspend(reason.trim());
    setOpen(false);
    setReason("");
    setError(undefined);
  }

  return (
    <Dialog
      open={open}
      onOpenChange={setOpen}
      trigger={<Button variant="destructive">Suspend</Button>}
      title={`Suspend ${society.name}?`}
      description="It leaves the society directory, and its executives see this reason. Memberships stay as they are."
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <Button variant="destructive" onClick={confirm}>
            Suspend
          </Button>
        </>
      }
    >
      <TextAreaField
        label="Reason"
        maxLength={500}
        rows={3}
        value={reason}
        error={error}
        onChange={(event) => setReason(event.target.value)}
      />
    </Dialog>
  );
}

function ReactivateDialog({
  society,
  onReactivate,
}: {
  society: SocietyResponse;
  onReactivate: () => void;
}) {
  return (
    <Dialog
      trigger={<Button variant="outline">Reactivate</Button>}
      title={`Reactivate ${society.name}?`}
      description="It is listed for students again and the suspension reason is cleared."
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <DialogClose asChild>
            <Button onClick={onReactivate}>Reactivate</Button>
          </DialogClose>
        </>
      }
    />
  );
}
