"use client";

import { useCallback, useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { TextAreaField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { PageTab } from "@/components/shared/PageTab";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { Toast, type ToastVariant } from "@/components/shared/Toast";
import { ExecutivesPanel } from "@/components/executives/ExecutivesPanel";
import { RenewalQueue } from "@/components/membership/RenewalQueue";
import { ApiError, apiFetch, apiJson } from "@/lib/api";
import { formatSydneyDate, formatSydneyYear } from "@/lib/dates";
import type {
  ExecutiveSocietyResponse,
  MemberResponse,
  PendingApplicationResponse,
} from "@/lib/types";
import { StatusPanel } from "./StatusPanel";
import {
  isArrayOf,
  isDateString,
  isObject,
  isString,
  oneOf,
  orNull,
} from "@/lib/validate";

type Decision = "approve" | "reject";
type Tab = "applications" | "members" | "executives" | "renewals";

type Load =
  | { state: "loading" }
  | { state: "error"; status: number }
  | {
      state: "ready";
      societyName: string;
      suspended: boolean;
      suspensionReason: string | null;
      applications: PendingApplicationResponse[];
      members: MemberResponse[];
    };

type Notice = { variant: ToastVariant; message: string };

// What each list must look like before the page uses it; anything else is ApiResponseError
const isPendingApplication = (
  value: unknown,
): value is PendingApplicationResponse =>
  isObject(value) &&
  isString(value.applicationId) &&
  isString(value.displayName) &&
  isDateString(value.appliedAt);

const isMember = (value: unknown): value is MemberResponse =>
  isObject(value) &&
  isString(value.membershipId) &&
  isString(value.displayName) &&
  isDateString(value.joinedAt) &&
  orNull(isDateString)(value.expiresAt) &&
  oneOf(["ACTIVE", "EXPIRED", "REVOKED"])(value.status) &&
  orNull(isDateString)(value.revokedAt) &&
  orNull(isString)(value.revocationReason);

const isExecutiveSociety = (
  value: unknown,
): value is ExecutiveSocietyResponse =>
  isObject(value) &&
  isString(value.societyId) &&
  isString(value.name) &&
  typeof value.pendingApplications === "number" &&
  oneOf(["PENDING", "APPROVED", "REJECTED", "SUSPENDED"])(value.status) &&
  orNull(isString)(value.suspensionReason);

const listOf =
  <T,>(item: (value: unknown) => value is T) =>
  (value: unknown): value is T[] =>
    isArrayOf(value, item);

/**
 * Storyboard 5: a society's executives approve or reject its pending membership applications,
 * seeing only each applicant's display name and application date, and see who its members are.
 */
export function ApplicationsReview({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [tab, setTab] = useState<Tab>("applications");
  const [rejected, setRejected] = useState<PendingApplicationResponse[]>([]);
  const [notice, setNotice] = useState<Notice>();
  const [problem, setProblem] = useState<string>();
  const [membersProblem, setMembersProblem] = useState<string>();
  const [refreshingMembers, setRefreshingMembers] = useState(false);
  const [deciding, setDeciding] = useState<string>();
  const [expiry] = useState(() => `31 Dec ${formatSydneyYear(new Date())}`);
  const dismissNotice = useCallback(() => setNotice(undefined), []);
  const base = `/societies/${encodeURIComponent(societyId)}`;

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      apiJson(`${base}/applications`, listOf(isPendingApplication)),
      apiJson(`${base}/members`, listOf(isMember)),
      apiJson("/executive/societies", listOf(isExecutiveSociety)),
    ])
      .then(([applications, members, societies]) => {
        if (cancelled) return;
        const society = societies.find((s) => s.societyId === societyId);
        setLoad({
          state: "ready",
          societyName: society?.name ?? "Your society",
          suspended: society?.status === "SUSPENDED",
          suspensionReason: society?.suspensionReason ?? null,
          applications,
          members,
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
  }, [base, societyId]);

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

  async function refreshMembers(saved = "Approval saved.") {
    setRefreshingMembers(true);
    try {
      const members = await apiJson(`${base}/members`, listOf(isMember));
      setLoad((current) =>
        current.state === "ready" ? { ...current, members } : current,
      );
      setMembersProblem(undefined);
    } catch {
      setMembersProblem(`${saved} The member list could not be refreshed.`);
    } finally {
      setRefreshingMembers(false);
    }
  }

  // Revokes a membership with the executive's reason, then replaces that row with the saved one. Resolves to a
  // message when the revoke failed and can be retried, so the dialog stays open with the reason still typed.
  async function revoke(
    member: MemberResponse,
    reason: string,
  ): Promise<string | undefined> {
    setDeciding(member.membershipId);
    setProblem(undefined);
    try {
      const response = await apiFetch(
        `${base}/members/${member.membershipId}/revoke`,
        {
          method: "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify({ reason }),
        },
      );
      // The revocation has succeeded once the request resolves. Show the row as revoked straight away, from the
      // saved response if it can be read and from what was sent if not, so it never offers Revoke again. An
      // unreadable body then triggers a reload for the real values instead of reporting a failed mutation.
      let revoked: MemberResponse | undefined;
      try {
        const body: unknown = await response.json();
        // Only trust details that describe this member's revocation; anything else counts as unusable
        revoked = isRevokedMember(body, member) ? body : undefined;
      } catch {
        revoked = undefined;
      }
      const saved: MemberResponse = revoked ?? {
        ...member,
        status: "REVOKED",
        revokedAt: new Date().toISOString(),
        revocationReason: reason,
      };
      setLoad((current) =>
        current.state === "ready"
          ? {
              ...current,
              members: current.members.map((m) =>
                m.membershipId === saved.membershipId ? saved : m,
              ),
            }
          : current,
      );
      if (revoked === undefined) await refreshMembers("Revocation saved.");
      setNotice({
        variant: "error",
        message: `${member.displayName}'s membership revoked · status Revoked`,
      });
      return undefined;
    } catch (error) {
      if (error instanceof ApiError && error.code === "LAST_PRESIDENT") {
        // Nothing changed: the society keeps its only president until another is assigned
        return "Assign another president before revoking the last one.";
      }
      if (
        error instanceof ApiError &&
        (error.status === 404 || error.status === 409)
      ) {
        // Someone else revoked it first, or it is gone: show what is true now
        await refreshMembers();
        setProblem(
          `${member.displayName}'s membership was already changed. The member list is up to date.`,
        );
        return undefined;
      }
      if (error instanceof ApiError && error.status === 422) {
        // The server refuses an executive revoking their own membership
        return "You can't revoke your own membership.";
      }
      return `${member.displayName}'s membership could not be revoked. Try again.`;
    } finally {
      setDeciding(undefined);
    }
  }

  async function decide(
    application: PendingApplicationResponse,
    decision: Decision,
  ) {
    setDeciding(application.applicationId);
    setProblem(undefined);
    try {
      const response = await apiFetch(
        `${base}/applications/${application.applicationId}/${decision}`,
        {
          method: "POST",
        },
      );
      // A successful mutation is committed even if reading details or refreshing fails.
      remove(application.applicationId);
      if (decision === "approve") {
        setTab("members");
        setNotice({
          variant: "success",
          message: `${application.displayName} approved · membership Active`,
        });
        const details: unknown = await response.json().catch(() => undefined);
        if (
          typeof details === "object" &&
          details !== null &&
          "expiresAt" in details &&
          typeof details.expiresAt === "string" &&
          Number.isFinite(Date.parse(details.expiresAt))
        ) {
          setNotice({
            variant: "success",
            message: `${application.displayName} approved · membership Active until ${formatSydneyDate(details.expiresAt)}`,
          });
        }
        await refreshMembers();
      } else {
        setRejected((list) => [application, ...list]);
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
        <span className="sr-only">Loading your society</span>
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
          Sign in with your student credential to manage your society.
        </StatusPanel>
      );
    }
    return (
      <StatusPanel icon="error" title="Unable to load your society">
        Refresh the page to try again.
      </StatusPanel>
    );
  }

  return (
    <div className="flex flex-col gap-10">
      {notice !== undefined && (
        <Toast variant={notice.variant} onDismiss={dismissNotice}>
          {notice.message}
        </Toast>
      )}
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageHeading title={load.societyName} subtitle="Manage your society" />
        <Button
          href={`/my-society/${encodeURIComponent(societyId)}/edit`}
          variant="outline"
        >
          Edit society page
        </Button>
      </div>
      {load.suspended && (
        <AlertBanner
          variant="warning"
          title="This society is suspended"
          className="max-w-5xl"
        >
          {load.suspensionReason !== null &&
            `Reason from the admin: "${load.suspensionReason}". `}
          Votes are paused and it&apos;s hidden from the society directory until
          an admin reactivates it.
        </AlertBanner>
      )}
      <div className="flex flex-wrap gap-3">
        <Button
          variant="outline"
          href={`/my-society/${encodeURIComponent(societyId)}/events/check-in`}
        >
          Event check-in
        </Button>
        <Button
          variant="outline"
          href={`/my-society/${encodeURIComponent(societyId)}/membership-proof`}
        >
          Verify membership
        </Button>
        <Button
          variant="outline"
          href={`/my-society/${encodeURIComponent(societyId)}/votes`}
        >
          Votes
        </Button>
        <Button
          variant="outline"
          href={`/my-society/${encodeURIComponent(societyId)}/events`}
        >
          Events
        </Button>
      </div>
      <div className="flex flex-col gap-8">
        <div className="flex max-w-5xl items-end border-b border-border-grey">
          <PageTab
            selected={tab === "applications"}
            count={load.applications.length}
            onClick={() => setTab("applications")}
          >
            Applications
          </PageTab>
          <PageTab
            selected={tab === "members"}
            count={load.members.length}
            onClick={() => setTab("members")}
          >
            Members
          </PageTab>
          <PageTab
            selected={tab === "executives"}
            onClick={() => setTab("executives")}
          >
            Executives
          </PageTab>
          {!load.suspended && (
            <PageTab
              selected={tab === "renewals"}
              onClick={() => setTab("renewals")}
            >
              Renewals
            </PageTab>
          )}
        </div>
        {problem !== undefined && (
          <AlertBanner
            variant="warning"
            title={problem}
            className="max-w-5xl"
          />
        )}
        {membersProblem !== undefined && (
          <AlertBanner
            variant="warning"
            title={membersProblem}
            className="max-w-5xl"
          >
            The member count and list may be out of date.{" "}
            <Button
              variant="outline"
              disabled={refreshingMembers}
              onClick={() => refreshMembers()}
            >
              {refreshingMembers ? "Refreshing members" : "Refresh members"}
            </Button>
          </AlertBanner>
        )}
        {tab === "renewals" ? (
          load.suspended ? (
            <StatusPanel icon="info" title="Renewals paused">
              Renewal decisions are unavailable while this society is suspended.
            </StatusPanel>
          ) : (
            <RenewalQueue key={societyId} societyId={societyId} />
          )
        ) : tab === "executives" ? (
          <ExecutivesPanel societyId={societyId} members={load.members} />
        ) : tab === "applications" ? (
          <>
            {load.applications.length === 0 ? (
              <StatusPanel icon="info" title="No pending applications">
                New applications to join your society will show up here.
              </StatusPanel>
            ) : (
              <Table
                className="max-w-5xl"
                columns={[
                  { header: "Applicant", className: "w-1/3" },
                  { header: "Applied", className: "w-1/5" },
                  { header: "Actions" },
                ]}
                rows={load.applications.map((application) => ({
                  id: application.applicationId,
                  cells: [
                    application.displayName,
                    <span key="applied" className="whitespace-nowrap">
                      {formatSydneyDate(application.appliedAt)}
                    </span>,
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
            {rejected.length > 0 && (
              <ul
                className="flex flex-col gap-3"
                aria-label="Rejected just now"
              >
                {rejected.map((application) => (
                  <li
                    key={application.applicationId}
                    className="flex items-center gap-4"
                  >
                    <span className="flex w-96 justify-between rounded-md border border-border-grey px-6 py-4 text-body">
                      <span>{application.displayName}</span>
                      <span>{formatSydneyDate(application.appliedAt)}</span>
                    </span>
                    <StatusBadge variant="rejected" />
                  </li>
                ))}
              </ul>
            )}
          </>
        ) : membersProblem !== undefined && load.members.length === 0 ? (
          <StatusPanel icon="warning" title="Member list unavailable">
            Approval was saved. Refresh the member list to see current members.
          </StatusPanel>
        ) : load.members.length === 0 ? (
          <StatusPanel icon="info" title="No members yet">
            Students you approve show up here.
          </StatusPanel>
        ) : (
          <Table
            className="max-w-5xl"
            columns={[
              { header: "Member", className: "w-1/3" },
              { header: "Joined", className: "w-1/5" },
              { header: "Membership" },
              { header: "", className: "w-1/6" },
            ]}
            rows={load.members.map((member) => ({
              id: member.membershipId,
              cells: [
                member.displayName,
                <span key="joined" className="whitespace-nowrap">
                  {formatSydneyDate(member.joinedAt)}
                </span>,
                <MembershipBadge key="membership" member={member} />,
                member.status === "REVOKED" ? null : (
                  <RevokeDialog
                    key="revoke"
                    member={member}
                    disabled={deciding === member.membershipId}
                    onRevoke={revoke}
                  />
                ),
              ],
            }))}
          />
        )}
      </div>
    </div>
  );
}

function MembershipBadge({ member }: { member: MemberResponse }) {
  if (member.status === "EXPIRED") return <StatusBadge variant="expired" />;
  if (member.status === "REVOKED") {
    return (
      <div className="flex flex-col items-start gap-1">
        <StatusBadge variant="revoked" />
        {member.revokedAt !== null && (
          <span className="text-footnote text-secondary-text">
            Revoked {formatSydneyDate(member.revokedAt)}
            {member.revocationReason !== null &&
              ` · ${member.revocationReason}`}
          </span>
        )}
      </div>
    );
  }
  return (
    <StatusBadge variant="active">
      {member.expiresAt === null
        ? "Active"
        : `Active until ${formatSydneyDate(member.expiresAt)}`}
    </StatusBadge>
  );
}

function DecisionDialog({
  application,
  decision,
  expiry,
  disabled,
  onConfirm,
}: {
  application: PendingApplicationResponse;
  decision: Decision;
  expiry: string;
  disabled: boolean;
  onConfirm: (
    application: PendingApplicationResponse,
    decision: Decision,
  ) => void;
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

function isRevokedMember(
  body: unknown,
  member: MemberResponse,
): body is MemberResponse {
  if (typeof body !== "object" || body === null) return false;
  const candidate = body as Partial<MemberResponse>;
  return (
    candidate.membershipId === member.membershipId &&
    candidate.status === "REVOKED" &&
    typeof candidate.revokedAt === "string" &&
    typeof candidate.displayName === "string"
  );
}

function RevokeDialog({
  member,
  disabled,
  onRevoke,
}: {
  member: MemberResponse;
  disabled: boolean;
  onRevoke: (
    member: MemberResponse,
    reason: string,
  ) => Promise<string | undefined>;
}) {
  const [open, setOpen] = useState(false);
  const [reason, setReason] = useState("");
  const [error, setError] = useState<string>();
  const [sending, setSending] = useState(false);

  async function confirm() {
    if (reason.trim() === "") {
      setError("Give a reason for revoking this membership.");
      return;
    }
    setSending(true);
    setError(undefined);
    // Close only once the revoke went through, so a failure keeps what the executive typed
    const failure = await onRevoke(member, reason.trim());
    setSending(false);
    if (failure !== undefined) {
      setError(failure);
      return;
    }
    setOpen(false);
    setReason("");
  }

  return (
    <Dialog
      open={open}
      onOpenChange={setOpen}
      trigger={
        <Button
          variant="destructive"
          disabled={disabled}
          aria-label={`Revoke ${member.displayName}`}
        >
          Revoke
        </Button>
      }
      title={`Revoke ${member.displayName}'s membership?`}
      description="They lose access straight away and their credential stops working. They'll see the revocation on their dashboard, but not your reason."
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <Button
            variant="destructive"
            disabled={sending}
            onClick={() => void confirm()}
          >
            Revoke
          </Button>
        </>
      }
    >
      <TextAreaField
        label="Reason"
        helper="Only your society's executives can see this."
        maxLength={500}
        rows={3}
        value={reason}
        error={error}
        onChange={(event) => setReason(event.target.value)}
      />
    </Dialog>
  );
}
