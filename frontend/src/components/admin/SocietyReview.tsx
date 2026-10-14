"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { TextAreaField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { ApiError, apiFetch } from "@/lib/api";
import type { SocietyResponse } from "@/lib/types";

type Outcome = { variant: "success" | "error"; title: string };

function formatDate(iso: string) {
  return new Date(iso).toLocaleDateString("en-AU", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}

function reviewError(error: unknown) {
  if (error instanceof ApiError && error.status === 409) {
    return "Someone already reviewed this request.";
  }
  if (error instanceof ApiError && error.status === 404) {
    return "This request no longer exists.";
  }
  return "Unable to save the decision. Try again.";
}

async function loadPending() {
  const response = await apiFetch("/admin/societies/pending");
  return (await response.json()) as SocietyResponse[];
}

/** H18CBANANA-8: an admin approves or rejects pending society requests. */
export function SocietyReview() {
  const [pending, setPending] = useState<SocietyResponse[]>();
  const [loadFailed, setLoadFailed] = useState(false);
  const [outcome, setOutcome] = useState<Outcome>();

  useEffect(() => {
    let cancelled = false;
    loadPending()
      .then((societies) => {
        if (!cancelled) {
          setPending(societies);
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

  async function decide(
    society: SocietyResponse,
    action: "approve" | "reject",
    reason?: string,
  ) {
    setOutcome(undefined);
    try {
      await apiFetch("/auth/csrf");
      await apiFetch(`/admin/societies/${society.id}/${action}`, {
        method: "POST",
        ...(action === "reject" && {
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ reason }),
        }),
      });
      setPending((current) =>
        current?.filter((item) => item.id !== society.id),
      );
      setOutcome({
        variant: "success",
        title:
          action === "approve"
            ? `${society.name} approved`
            : `${society.name} rejected`,
      });
    } catch (failure) {
      setOutcome({ variant: "error", title: reviewError(failure) });
    }
  }

  return (
    <div className="flex flex-col gap-8">
      <PageHeading
        title="Society requests"
        subtitle="Approve or reject requests for new societies, oldest first."
      />
      {outcome !== undefined && (
        <AlertBanner variant={outcome.variant} title={outcome.title} />
      )}
      {loadFailed && (
        <AlertBanner
          variant="error"
          title="Unable to load society requests. Refresh to try again."
        />
      )}
      {pending !== undefined && pending.length === 0 && (
        <div className="flex flex-col items-center gap-3 rounded-lg bg-grey-background px-8 py-12 text-center">
          <StatusIcon variant="info" className="size-14" />
          <h2 className="text-headline">No requests waiting</h2>
          <p className="text-subheadline text-secondary-text">
            New society requests from students will appear here.
          </p>
        </div>
      )}
      {pending !== undefined && pending.length > 0 && (
        <Table
          columns={[
            { header: "Society", className: "w-1/4" },
            { header: "Description", className: "w-2/5" },
            { header: "Requested" },
            { header: "Decision" },
          ]}
          rows={pending.map((society) => ({
            id: society.id,
            cells: [
              society.name,
              society.description,
              formatDate(society.createdAt),
              <div key="actions" className="flex gap-2">
                <ApproveDialog
                  society={society}
                  onApprove={() => decide(society, "approve")}
                />
                <RejectDialog
                  society={society}
                  onReject={(reason) => decide(society, "reject", reason)}
                />
              </div>,
            ],
          }))}
        />
      )}
    </div>
  );
}

function ApproveDialog({
  society,
  onApprove,
}: {
  society: SocietyResponse;
  onApprove: () => void;
}) {
  return (
    <Dialog
      trigger={<Button>Approve</Button>}
      title={`Approve ${society.name}?`}
      description="The society becomes active and is listed for students."
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <DialogClose asChild>
            <Button onClick={onApprove}>Approve</Button>
          </DialogClose>
        </>
      }
    />
  );
}

function RejectDialog({
  society,
  onReject,
}: {
  society: SocietyResponse;
  onReject: (reason: string) => void;
}) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string>();

  function confirm() {
    if (reason.trim() === "") {
      setError("Give the student a reason.");
      return;
    }
    onReject(reason.trim());
    setOpen(false);
    setReason("");
    setError(undefined);
  }

  return (
    <Dialog
      open={open}
      onOpenChange={setOpen}
      trigger={<Button variant="destructive">Reject</Button>}
      title={`Reject ${society.name}?`}
      description="The student sees this reason with their request."
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <Button variant="destructive" onClick={confirm}>
            Reject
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
