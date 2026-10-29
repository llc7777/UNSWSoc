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
import { CreateVoteForm } from "./CreateVoteForm";

type Load =
  | { state: "loading" }
  | { state: "error"; status: number }
  | { state: "ready"; societyName: string; votes: VoteResponse[] };

const dateTimeFormat = new Intl.DateTimeFormat("en-AU", {
  day: "numeric",
  month: "short",
  year: "numeric",
  hour: "numeric",
  minute: "2-digit",
  timeZone: "Australia/Sydney",
});
const formatDateTime = (value: string) =>
  dateTimeFormat.format(new Date(value));

const json = <T,>(path: string) =>
  apiFetch(path).then((r) => r.json() as Promise<T>);

const newestFirst = (a: VoteResponse, b: VoteResponse) =>
  b.opensAt.localeCompare(a.opensAt);

// The backend stores OPEN for every live vote, so upcoming and closed come from the times
function VoteBadge({ vote, now }: { vote: VoteResponse; now: number }) {
  if (vote.status === "CANCELLED")
    return <StatusBadge variant="neutral">Cancelled</StatusBadge>;
  if (now < Date.parse(vote.opensAt))
    return <StatusBadge variant="info">Upcoming</StatusBadge>;
  if (now < Date.parse(vote.closesAt))
    return <StatusBadge variant="active">Open</StatusBadge>;
  return <StatusBadge variant="neutral">Closed</StatusBadge>;
}

/** H18CBANANA-26: a society's executives create votes for AGM elections and motions. */
export function SocietyVotes({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [creating, setCreating] = useState(false);
  const [created, setCreated] = useState<string>();
  const [now, setNow] = useState(() => Date.now());
  const dismissCreated = useCallback(() => setCreated(undefined), []);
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

  function add(vote: VoteResponse) {
    setLoad((current) =>
      current.state === "ready"
        ? { ...current, votes: [vote, ...current.votes].sort(newestFirst) }
        : current,
    );
    setNow(Date.now());
    setCreating(false);
    setCreated(`"${vote.title}" created`);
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
      {created !== undefined && (
        <Toast variant="success" onDismiss={dismissCreated}>
          {created}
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
      {creating ? (
        <CreateVoteForm
          societyId={societyId}
          onCreated={add}
          onCancel={() => setCreating(false)}
        />
      ) : (
        <Button className="self-start" onClick={() => setCreating(true)}>
          Create vote
        </Button>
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
            ],
          }))}
        />
      )}
    </div>
  );
}
