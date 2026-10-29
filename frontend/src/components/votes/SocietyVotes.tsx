"use client";

import { useCallback, useEffect, useState } from "react";
import { StatusPanel } from "@/components/applications/StatusPanel";
import { Button } from "@/components/shared/Button";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { Table } from "@/components/shared/Table";
import { Toast } from "@/components/shared/Toast";
import { ApiError, apiFetch } from "@/lib/api";
import type { ExecutiveSocietyResponse, VoteResponse } from "@/lib/types";
import { VoteBadge, formatDateTime } from "./VoteBadge";
import { VoteForm } from "./VoteForm";

type Load =
  | { state: "loading" }
  | { state: "error"; status: number }
  | { state: "ready"; societyName: string; votes: VoteResponse[] };

// Which form is open: none, a new vote, or the vote being edited
type Editing =
  { mode: "none" } | { mode: "create" } | { mode: "edit"; vote: VoteResponse };

const json = <T,>(path: string) =>
  apiFetch(path).then((r) => r.json() as Promise<T>);

const newestFirst = (a: VoteResponse, b: VoteResponse) =>
  b.opensAt.localeCompare(a.opensAt);

const ballotsCast = (count: number) =>
  count === 1 ? "1 vote cast" : `${count} votes cast`;

/** H18CBANANA-26: a society's executives create and edit votes for AGM elections and motions. */
export function SocietyVotes({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [editing, setEditing] = useState<Editing>({ mode: "none" });
  const [saved, setSaved] = useState<string>();
  const [now, setNow] = useState(() => Date.now());
  const dismissSaved = useCallback(() => setSaved(undefined), []);
  const base = `/societies/${encodeURIComponent(societyId)}`;

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      json<VoteResponse[]>(`${base}/votes`),
      json<ExecutiveSocietyResponse[]>("/executive/societies"),
    ])
      .then(([votes, societies]) => {
        if (cancelled) return;
        const society = societies.find((s) => s.societyId === societyId);
        if (society === undefined) {
          setLoad({ state: "error", status: 403 });
          return;
        }
        setLoad({ state: "ready", societyName: society.name, votes });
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

  function save(vote: VoteResponse) {
    const created = editing.mode === "create";
    setLoad((current) =>
      current.state === "ready"
        ? {
            ...current,
            votes: [
              vote,
              ...current.votes.filter((v) => v.voteId !== vote.voteId),
            ].sort(newestFirst),
          }
        : current,
    );
    setNow(Date.now());
    setEditing({ mode: "none" });
    setSaved(created ? `"${vote.title}" created` : `"${vote.title}" saved`);
  }

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your society&apos;s votes</span>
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
      <StatusPanel icon="error" title="Unable to load your society's votes">
        Refresh the page to try again.
      </StatusPanel>
    );
  }

  return (
    <div className="flex flex-col gap-10">
      {saved !== undefined && (
        <Toast variant="success" onDismiss={dismissSaved}>
          {saved}
        </Toast>
      )}
      <PageHeading
        title={load.societyName}
        subtitle="Votes for AGM elections and motions"
        back={{
          href: `/my-society/${encodeURIComponent(societyId)}/applications`,
          label: "Applications and members",
        }}
      />
      {editing.mode === "none" ? (
        <Button
          className="self-start"
          onClick={() => setEditing({ mode: "create" })}
        >
          Create vote
        </Button>
      ) : (
        <VoteForm
          key={editing.mode === "edit" ? editing.vote.voteId : "new"}
          societyId={societyId}
          vote={editing.mode === "edit" ? editing.vote : undefined}
          onSaved={save}
          onCancel={() => setEditing({ mode: "none" })}
        />
      )}
      {load.votes.length === 0 ? (
        <StatusPanel icon="info" title="No votes yet">
          Votes you create show up here for your members.
        </StatusPanel>
      ) : (
        <Table
          className="max-w-5xl"
          columns={[
            { header: "Vote", className: "w-1/3" },
            { header: "Opens" },
            { header: "Closes" },
            { header: "Options" },
            { header: "Status" },
            { header: "Actions" },
          ]}
          rows={load.votes.map((vote) => ({
            id: vote.voteId,
            cells: [
              vote.title,
              <span key="opens" className="whitespace-nowrap">
                {formatDateTime(vote.opensAt)}
              </span>,
              <span key="closes" className="whitespace-nowrap">
                {formatDateTime(vote.closesAt)}
              </span>,
              vote.options.map((o) => o.label).join(", "),
              <VoteBadge key="status" vote={vote} now={now} />,
              vote.ballotCount > 0 ? (
                <StatusBadge key="actions" variant="neutral">
                  Locked · {ballotsCast(vote.ballotCount)}
                </StatusBadge>
              ) : (
                <Button
                  key="actions"
                  variant="outline"
                  aria-label={`Edit ${vote.title}`}
                  onClick={() => setEditing({ mode: "edit", vote })}
                >
                  Edit
                </Button>
              ),
            ],
          }))}
        />
      )}
    </div>
  );
}
