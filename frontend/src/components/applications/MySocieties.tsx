"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { ApiError, apiFetch } from "@/lib/api";

// GET /executive/societies (H18CBANANA-11)
export type ExecutiveSociety = {
  societyId: string;
  name: string;
  pendingApplications: number;
};

type Load =
  | { state: "loading" }
  | { state: "error"; message: string }
  | { state: "ready"; societies: ExecutiveSociety[] };

function waiting(count: number) {
  if (count === 0) return "No applications waiting";
  return count === 1
    ? "1 application waiting"
    : `${count} applications waiting`;
}

/** The societies the signed-in user runs, each linking to its membership applications. */
export function MySocieties() {
  const [load, setLoad] = useState<Load>({ state: "loading" });

  useEffect(() => {
    let cancelled = false;
    apiFetch("/executive/societies")
      .then((response) => response.json() as Promise<ExecutiveSociety[]>)
      .then((societies) => {
        if (!cancelled) setLoad({ state: "ready", societies });
      })
      .catch((error: unknown) => {
        if (cancelled) return;
        setLoad({
          state: "error",
          message:
            error instanceof ApiError && error.status === 401
              ? "Sign in to see the societies you run."
              : "We couldn't load your societies. Refresh the page to try again.",
        });
      });
    return () => {
      cancelled = true;
    };
  }, []);

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your societies</span>
      </div>
    );
  }

  if (load.state === "error") {
    return <AlertBanner variant="error" title={load.message} />;
  }

  if (load.societies.length === 0) {
    return (
      <div className="flex flex-col items-center gap-3 rounded-lg bg-grey-background px-8 py-12 text-center">
        <StatusIcon variant="info" className="size-14" />
        <h2 className="text-title-3">You don&apos;t run a society yet</h2>
        <p className="text-body text-secondary-text">
          Societies you&apos;re an executive of will show up here.
        </p>
      </div>
    );
  }

  return (
    <ul className="flex flex-col gap-4">
      {load.societies.map((society) => (
        <li key={society.societyId}>
          <TextTile title={society.name}>
            <div className="flex items-center justify-between gap-4">
              <p className="text-body text-secondary-text">
                {waiting(society.pendingApplications)}
              </p>
              <Button href={`/my-society/${society.societyId}/applications`}>
                Review applications
              </Button>
            </div>
          </TextTile>
        </li>
      ))}
    </ul>
  );
}
