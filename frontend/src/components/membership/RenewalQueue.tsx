"use client";

import { useEffect, useRef, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { TextAreaField } from "@/components/shared/InputField";
import { Table } from "@/components/shared/Table";
import { formatSydneyDate } from "@/lib/dates";
import {
  loadPendingRenewals,
  renewalAction,
  renewalProblem,
} from "@/lib/renewals";
import type { MembershipRenewal } from "@/lib/renewal-types";

export function RenewalQueue({ societyId }: { societyId: string }) {
  const [requests, setRequests] = useState<MembershipRenewal[]>();
  const [error, setError] = useState<string>();
  const [notice, setNotice] = useState<string>();
  const [revision, setRevision] = useState(0);
  const [busy, setBusy] = useState(false);
  const [rejecting, setRejecting] = useState<MembershipRenewal>();
  const [reason, setReason] = useState("");
  const actionController = useRef<AbortController | null>(null);
  useEffect(() => () => actionController.current?.abort(), []);
  useEffect(() => {
    const controller = new AbortController();
    loadPendingRenewals(societyId, controller.signal)
      .then((items) => {
        if (!controller.signal.aborted) {
          setRequests(items);
          setError(undefined);
        }
      })
      .catch((failure: unknown) => {
        if (!controller.signal.aborted) setError(renewalProblem(failure));
      });
    return () => controller.abort();
  }, [societyId, revision]);

  async function decide(item: MembershipRenewal, action: "approve" | "reject") {
    actionController.current?.abort();
    const controller = new AbortController();
    actionController.current = controller;
    setBusy(true);
    setError(undefined);
    setNotice(undefined);
    try {
      const result = await renewalAction(
        societyId,
        item.renewalId,
        action,
        controller.signal,
        action === "reject" ? { reason: reason.trim() } : undefined,
      );
      if (controller.signal.aborted) return;
      setRequests((items) =>
        items?.filter((value) => value.renewalId !== result.renewalId),
      );
      setRejecting(undefined);
      setNotice(
        result.status === "FAILED" || result.status === "EXPIRED"
          ? `${item.memberName}'s renewal could not be ${action === "approve" ? "approved" : "rejected"} because its eligibility changed or the request expired. Their membership expiry has not changed.`
          : action === "approve"
            ? `${item.memberName}'s renewal approved. They can now collect their replacement credential. Their expiry has not changed yet.`
            : `${item.memberName}'s renewal rejected. Their membership expiry has not changed.`,
      );
    } catch (failure) {
      if (!controller.signal.aborted) setError(renewalProblem(failure));
    } finally {
      if (!controller.signal.aborted) setBusy(false);
    }
  }

  return (
    <section className="flex flex-col gap-5">
      <h2 className="text-title-3">Membership renewals</h2>
      <p>
        Approval permits credential collection. It does not extend membership
        until issuance is confirmed.
      </p>
      {error && <AlertBanner variant="warning" title={error} />}
      {notice && <AlertBanner variant="success" title={notice} />}
      {!requests && !error && <p role="status">Loading renewal requests...</p>}
      {requests?.length === 0 && <p>No renewals awaiting approval.</p>}
      {requests && requests.length > 0 && (
        <Table
          columns={[
            { header: "Member" },
            { header: "Requested" },
            { header: "Current expiry" },
            { header: "Actions" },
          ]}
          rows={requests.map((item) => ({
            id: item.renewalId,
            cells: [
              item.memberName,
              formatSydneyDate(item.requestedAt),
              item.previousExpiry
                ? formatSydneyDate(item.previousExpiry)
                : "No expiry",
              <div key="actions" className="flex gap-3">
                <Button
                  disabled={busy}
                  onClick={() => decide(item, "approve")}
                  aria-label={`Approve renewal for ${item.memberName}`}
                >
                  Approve
                </Button>
                <Button
                  variant="destructive"
                  disabled={busy}
                  onClick={() => {
                    setRejecting(item);
                    setReason("");
                  }}
                >
                  Reject renewal for {item.memberName}
                </Button>
              </div>,
            ],
          }))}
        />
      )}
      <Button
        variant="outline"
        className="self-start"
        disabled={busy}
        onClick={() => setRevision((value) => value + 1)}
      >
        Refresh renewals
      </Button>
      <Dialog
        open={Boolean(rejecting)}
        onOpenChange={(open) => {
          if (!open && !busy) setRejecting(undefined);
        }}
        title={`Reject ${rejecting?.memberName ?? "member"}'s renewal?`}
        description="The member will see your reason. Their current expiry stays the same."
        actions={
          <>
            <DialogClose asChild>
              <Button variant="outline" disabled={busy}>
                Cancel
              </Button>
            </DialogClose>
            <Button
              variant="destructive"
              disabled={busy || !reason.trim()}
              onClick={() => rejecting && decide(rejecting, "reject")}
            >
              Reject renewal
            </Button>
          </>
        }
      >
        <TextAreaField
          label="Reason for rejection"
          value={reason}
          maxLength={500}
          onChange={(event) => setReason(event.target.value)}
        />
      </Dialog>
    </section>
  );
}
