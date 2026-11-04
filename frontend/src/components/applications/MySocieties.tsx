"use client";

import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";
import { Button } from "@/components/shared/Button";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { ApiError, apiFetch } from "@/lib/api";
import { StatusPanel } from "./StatusPanel";
import type { ExecutiveSocietyResponse } from "@/lib/types";

type Load =
  | { state: "loading" }
  | { state: "error"; signedOut: boolean }
  | { state: "ready"; societies: ExecutiveSocietyResponse[] };

function waiting(count: number) {
  if (count === 0) return "No applications waiting";
  return count === 1
    ? "1 application waiting"
    : `${count} applications waiting`;
}

const applicationsHref = (societyId: string) =>
  `/my-society/${societyId}/applications`;

/**
 * The My Society tab. Someone who runs one society goes straight to its page (Storyboard 5);
 * someone who runs several picks one here.
 */
export function MySocieties() {
  const router = useRouter();
  const [load, setLoad] = useState<Load>({ state: "loading" });

  useEffect(() => {
    let cancelled = false;
    apiFetch("/executive/societies")
      .then(
        (response) => response.json() as Promise<ExecutiveSocietyResponse[]>,
      )
      .then((societies) => {
        if (cancelled) return;
        if (societies.length === 1) {
          router.replace(applicationsHref(societies[0].societyId));
          return;
        }
        setLoad({ state: "ready", societies });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({
            state: "error",
            signedOut: error instanceof ApiError && error.status === 401,
          });
      });
    return () => {
      cancelled = true;
    };
  }, [router]);

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your societies</span>
      </div>
    );
  }

  if (load.state === "error") {
    return load.signedOut ? (
      <StatusPanel
        icon="warning"
        title="Sign in required"
        action={<Button href="/">Sign in</Button>}
      >
        Sign in with your student credential to see the societies you run.
      </StatusPanel>
    ) : (
      <StatusPanel icon="error" title="We couldn't load your societies">
        Refresh the page to try again.
      </StatusPanel>
    );
  }

  if (load.societies.length === 0) {
    return (
      <StatusPanel icon="info" title="You don't run a society yet">
        Societies you&apos;re an executive of will show up here.
      </StatusPanel>
    );
  }

  return (
    <ul className="flex flex-col gap-4">
      {load.societies.map((society) => (
        <li key={society.societyId}>
          <TextTile title={society.name}>
            <div className="flex flex-wrap items-center justify-between gap-4">
              <p className="text-body text-secondary-text">
                {society.status === "SUSPENDED"
                  ? "Suspended by an admin"
                  : waiting(society.pendingApplications)}
              </p>
              <div className="flex flex-wrap gap-3">
                <Button
                  variant="outline"
                  href={`/my-society/${encodeURIComponent(society.societyId)}/events/check-in`}
                >
                  Event check-in
                </Button>
                <Button href={applicationsHref(society.societyId)}>
                  Review applications
                </Button>
                <Button
                  variant="outline"
                  href={`/my-society/${encodeURIComponent(society.societyId)}/votes`}
                >
                  Votes
                </Button>
                <Button
                  variant="outline"
                  href={`/my-society/${encodeURIComponent(society.societyId)}/events`}
                >
                  Events
                </Button>
                <Button
                  href={`/my-society/${encodeURIComponent(society.societyId)}/edit`}
                  variant="outline"
                >
                  Edit society page
                </Button>
              </div>
            </div>
          </TextTile>
        </li>
      ))}
    </ul>
  );
}
