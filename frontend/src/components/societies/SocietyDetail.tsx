"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { ApiError, apiFetch } from "@/lib/api";
import { categoryLabel } from "@/lib/categories";
import type { SocietyDetailResponse } from "@/lib/types";

type Load =
  | { state: "loading" }
  | { state: "error"; message: string }
  | { state: "ready"; society: SocietyDetailResponse };

const back = { href: "/societies", label: "All societies" };

function loadErrorMessage(error: unknown) {
  // The backend answers 404 for missing and for not-yet-approved societies alike
  if (error instanceof ApiError && error.status === 404) {
    return "This society doesn't exist or isn't open to new members.";
  }
  return "We couldn't load this society. Refresh the page to try again.";
}

/**
 * One society's public page: description, category and executives, no member data.
 * GET /societies/{id} (H18CBANANA-9)
 */
export function SocietyDetail({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });

  useEffect(() => {
    let cancelled = false;
    apiFetch(`/societies/${encodeURIComponent(societyId)}`)
      .then((response) => response.json() as Promise<SocietyDetailResponse>)
      .then((society) => {
        if (!cancelled) setLoad({ state: "ready", society });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({ state: "error", message: loadErrorMessage(error) });
      });
    return () => {
      cancelled = true;
    };
  }, [societyId]);

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading society</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <>
        <PageHeading title="Society" back={back} />
        <AlertBanner variant="error" title={load.message} />
      </>
    );
  }

  const { society } = load;
  return (
    <>
      <div className="flex flex-wrap items-end justify-between gap-4">
        <PageHeading
          title={society.name}
          subtitle={categoryLabel(society.category)}
          back={back}
        />
        {/* Join, Pending and Member states arrive with H18CBANANA-10 */}
        <Button disabled>Join society</Button>
      </div>

      <TextTile title="About">
        <p className="whitespace-pre-line">{society.description}</p>
      </TextTile>

      <TextTile title="Executives">
        {society.executives.length === 0 ? (
          <p className="text-secondary-text">No executives listed yet.</p>
        ) : (
          <div className="flex flex-col gap-2">
            {society.executives.map((executive) => (
              <DetailRow
                key={`${executive.title}-${executive.displayName}`}
                variant="role"
                label={executive.title}
                value={executive.displayName}
              />
            ))}
          </div>
        )}
      </TextTile>
    </>
  );
}
