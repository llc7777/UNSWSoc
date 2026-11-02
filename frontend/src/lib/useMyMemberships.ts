"use client";

import { useCallback, useEffect, useState } from "react";
import { apiFetch } from "@/lib/api";
import type { MyMembershipResponse } from "@/lib/types";

export type MembershipsLoad =
  | { state: "loading" }
  | { state: "error" }
  | { state: "ready"; memberships: MyMembershipResponse[] };

// setTimeout can't wait longer than about 24.8 days; a focus refresh covers anything later
const MAX_TIMER_MS = 2_147_483_647;
// Wait a moment past the expiry so the backend agrees it has passed
const EXPIRY_GRACE_MS = 1000;

/** When the soonest active membership on the list ends, if any end in the future. */
function nextExpiry(memberships: MyMembershipResponse[], now: number) {
  let soonest: number | undefined;
  for (const membership of memberships) {
    if (membership.status !== "ACTIVE" || membership.expiresAt === null) {
      continue;
    }
    const ends = Date.parse(membership.expiresAt);
    if (ends > now && (soonest === undefined || ends < soonest)) {
      soonest = ends;
    }
  }
  return soonest;
}

/**
 * GET /me/memberships for pages that show or act on membership (H18CBANANA-67).
 * A failed request is an error, never an empty list. It loads again when the tab regains
 * focus and when the soonest active membership ends, and `now` moves with each load so
 * time-based reminders stay current.
 */
export function useMyMemberships() {
  const [load, setLoad] = useState<MembershipsLoad>({ state: "loading" });
  const [now, setNow] = useState(() => Date.now());
  const [attempt, setAttempt] = useState(0);

  const reload = useCallback(() => setAttempt((count) => count + 1), []);

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/memberships")
      .then((response) => response.json() as Promise<MyMembershipResponse[]>)
      .then((memberships) => {
        if (!cancelled) {
          setLoad({ state: "ready", memberships });
          setNow(Date.now());
        }
      })
      .catch(() => {
        if (!cancelled) setLoad({ state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, [attempt]);

  // Someone may leave the page open for days
  useEffect(() => {
    function refreshWhenVisible() {
      if (document.visibilityState === "visible") reload();
    }
    window.addEventListener("focus", refreshWhenVisible);
    document.addEventListener("visibilitychange", refreshWhenVisible);
    return () => {
      window.removeEventListener("focus", refreshWhenVisible);
      document.removeEventListener("visibilitychange", refreshWhenVisible);
    };
  }, [reload]);

  // Load again the moment an active membership ends, so an open page doesn't keep showing it as active
  useEffect(() => {
    if (load.state !== "ready") return;
    const current = Date.now();
    const ends = nextExpiry(load.memberships, current);
    if (ends === undefined || ends - current > MAX_TIMER_MS) return;
    const timer = setTimeout(reload, ends - current + EXPIRY_GRACE_MS);
    return () => clearTimeout(timer);
  }, [load, reload]);

  return { load, now, reload };
}
