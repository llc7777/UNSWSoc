"use client";

import { useEffect, useState, type FormEvent } from "react";
import { StatusPanel } from "@/components/applications/StatusPanel";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { SelectField, TextField } from "@/components/shared/InputField";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { ApiError, apiFetch } from "@/lib/api";
import type {
  AssignExecutiveRequest,
  MemberResponse,
  SocietyExecutiveResponse,
} from "@/lib/types";

type Load =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; executives: SocietyExecutiveResponse[] };

const isPresident = (executive: SocietyExecutiveResponse) =>
  executive.title.trim().toLowerCase() === "president";

function assignProblem(error: unknown) {
  if (error instanceof ApiError && error.status === 409)
    return "That member can't be made an executive. They may already be one, or no longer be an active member.";
  if (error instanceof ApiError && error.status === 403)
    return "Only the president can change executive roles.";
  return "The role wasn't assigned. Try again.";
}

function removeProblem(error: unknown, executive: SocietyExecutiveResponse) {
  if (error instanceof ApiError && error.status === 409)
    return `${executive.displayName} is the only president. Assign another president first.`;
  if (error instanceof ApiError && error.status === 403)
    return "Only the president can change executive roles.";
  return `${executive.displayName}'s role wasn't removed. Try again.`;
}

/**
 * H18CBANANA-31: a society's executives and their titles. The president can make an active member an
 * executive and remove roles, including handing over to a new president.
 */
export function ExecutivesPanel({
  societyId,
  members,
}: {
  societyId: string;
  members: MemberResponse[];
}) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [membershipId, setMembershipId] = useState("");
  const [title, setTitle] = useState("");
  const [problem, setProblem] = useState<string>();
  const [busy, setBusy] = useState(false);
  const base = `/societies/${encodeURIComponent(societyId)}/executives`;

  useEffect(() => {
    let cancelled = false;
    apiFetch(base)
      .then((r) => r.json() as Promise<SocietyExecutiveResponse[]>)
      .then((executives) => {
        if (!cancelled) setLoad({ state: "ready", executives });
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, [base]);

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading executives</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <StatusPanel icon="error" title="Unable to load executives">
        Refresh the page to try again.
      </StatusPanel>
    );
  }

  const { executives } = load;
  const canManage = executives.some((e) => e.you && isPresident(e));
  const activeMembers = members.filter((m) => m.status === "ACTIVE");

  async function assign(event: FormEvent) {
    event.preventDefault();
    if (membershipId === "" || title.trim() === "") {
      setProblem("Choose a member and give them a title.");
      return;
    }
    const body: AssignExecutiveRequest = { membershipId, title: title.trim() };
    setBusy(true);
    setProblem(undefined);
    try {
      const response = await apiFetch(base, {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      });
      const added = (await response.json()) as SocietyExecutiveResponse;
      setLoad({ state: "ready", executives: [...executives, added] });
      setMembershipId("");
      setTitle("");
    } catch (error) {
      setProblem(assignProblem(error));
    } finally {
      setBusy(false);
    }
  }

  async function remove(executive: SocietyExecutiveResponse) {
    setBusy(true);
    setProblem(undefined);
    try {
      await apiFetch(`${base}/${encodeURIComponent(executive.assignmentId)}`, {
        method: "DELETE",
      });
      setLoad({
        state: "ready",
        executives: executives.filter(
          (e) => e.assignmentId !== executive.assignmentId,
        ),
      });
    } catch (error) {
      setProblem(removeProblem(error, executive));
    } finally {
      setBusy(false);
    }
  }

  return (
    <div className="flex max-w-5xl flex-col gap-6">
      {problem !== undefined && (
        <AlertBanner variant="warning" title={problem} />
      )}
      <Table
        columns={[
          { header: "Executive", className: "w-1/3" },
          { header: "Title", className: "w-1/3" },
          ...(canManage ? [{ header: "Actions" }] : []),
        ]}
        rows={executives.map((executive) => ({
          id: executive.assignmentId,
          cells: [
            executive.you
              ? `${executive.displayName} (you)`
              : executive.displayName,
            executive.title,
            ...(canManage
              ? [
                  <RemoveDialog
                    key="remove"
                    executive={executive}
                    disabled={busy}
                    onConfirm={remove}
                  />,
                ]
              : []),
          ],
        }))}
      />
      {canManage && (
        <form
          onSubmit={assign}
          noValidate
          aria-label="Assign an executive role"
          className="flex flex-col gap-4 rounded-lg border border-border-grey p-6"
        >
          <h2 className="text-title-3">Assign a role</h2>
          <p className="text-body text-secondary-text">
            To hand over, assign the new president first, then remove your own
            role.
          </p>
          <div className="grid gap-4 sm:grid-cols-2">
            <SelectField
              label="Member"
              placeholder="Choose an active member"
              options={activeMembers.map((m) => ({
                value: m.membershipId,
                label: m.displayName,
              }))}
              value={membershipId}
              onChange={(e) => setMembershipId(e.target.value)}
            />
            <TextField
              label="Title"
              placeholder="Treasurer"
              maxLength={50}
              value={title}
              onChange={(e) => setTitle(e.target.value)}
            />
          </div>
          <Button type="submit" className="self-start" disabled={busy}>
            Assign role
          </Button>
        </form>
      )}
    </div>
  );
}

function RemoveDialog({
  executive,
  disabled,
  onConfirm,
}: {
  executive: SocietyExecutiveResponse;
  disabled: boolean;
  onConfirm: (executive: SocietyExecutiveResponse) => void;
}) {
  return (
    <Dialog
      trigger={
        <Button
          variant="destructive"
          disabled={disabled}
          aria-label={`Remove ${executive.displayName}`}
        >
          Remove
        </Button>
      }
      title={`Remove ${executive.displayName} as ${executive.title}?`}
      description={
        executive.you
          ? "You lose executive access to this society straight away."
          : "They lose executive access to this society straight away."
      }
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline">Cancel</Button>
          </DialogClose>
          <DialogClose asChild>
            <Button variant="destructive" onClick={() => onConfirm(executive)}>
              Remove
            </Button>
          </DialogClose>
        </>
      }
    />
  );
}
