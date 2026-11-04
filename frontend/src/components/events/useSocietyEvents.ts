"use client";

import { useEffect, useState } from "react";
import { ApiError, apiFetch } from "@/lib/api";
import type { EventResponse, ExecutiveSocietyResponse } from "@/lib/types";

export type SocietyEventsLoad =
  | { state: "loading" }
  | { state: "error"; status: number }
  | { state: "ready"; societyName: string; events: EventResponse[] };

const json = <T,>(path: string) =>
  apiFetch(path).then((r) => r.json() as Promise<T>);

export const eventsPath = (societyId: string) =>
  `/societies/${encodeURIComponent(societyId)}/events`;

export const manageEventsHref = (societyId: string) =>
  `/my-society/${encodeURIComponent(societyId)}/events`;

/**
 * The society's events for its executives, with the society's name. A society the user doesn't run is a 403,
 * the same as the backend answers for changing its events.
 */
export function useSocietyEvents(societyId: string) {
  const [load, setLoad] = useState<SocietyEventsLoad>({ state: "loading" });

  useEffect(() => {
    let cancelled = false;
    Promise.all([
      json<EventResponse[]>(eventsPath(societyId)),
      json<ExecutiveSocietyResponse[]>("/executive/societies"),
    ])
      .then(([events, societies]) => {
        if (cancelled) return;
        const society = societies.find((s) => s.societyId === societyId);
        setLoad(
          society === undefined
            ? { state: "error", status: 403 }
            : { state: "ready", societyName: society.name, events },
        );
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
  }, [societyId]);

  return [load, setLoad] as const;
}
