"use client";

import { useEffect, useState } from "react";
import { Button } from "@/components/shared/Button";
import { apiFetch } from "@/lib/api";
import type { ExecutiveSocietyResponse } from "@/lib/types";

const eventsHref = (societyId: string) =>
  `/my-society/${encodeURIComponent(societyId)}/events`;

/**
 * H18CBANANA-21: a shortcut from the dashboard to each society's Events page, for executives only.
 * Someone who runs more than one society gets one button per society, named after it.
 */
export function ExecutiveEventLinks() {
  const [societies, setSocieties] = useState<ExecutiveSocietyResponse[]>([]);

  useEffect(() => {
    let cancelled = false;
    apiFetch("/executive/societies")
      .then(
        (response) => response.json() as Promise<ExecutiveSocietyResponse[]>,
      )
      .then((mine) => {
        if (!cancelled) setSocieties(mine);
      })
      // Only a shortcut: if it can't load, the My Society tab still gets there
      .catch(() => undefined);
    return () => {
      cancelled = true;
    };
  }, []);

  if (societies.length === 1) {
    return (
      <Button variant="outline" href={eventsHref(societies[0].societyId)}>
        Manage events
      </Button>
    );
  }

  return (
    <>
      {[...societies]
        .sort((a, b) => a.name.localeCompare(b.name))
        .map((society) => (
          <Button
            key={society.societyId}
            variant="outline"
            href={eventsHref(society.societyId)}
          >
            {society.name} events
          </Button>
        ))}
    </>
  );
}
