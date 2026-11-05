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
/** How long before expiry the dashboard reminder appears (H18CBANANA-30). */
export const REMINDER_WINDOW_MS = 14 * 24 * 60 * 60 * 1000;
// An ACTIVE answer for a membership that has already ended is checked again a few times, then trusted,
// so a backend whose clock is behind can't cause endless refreshing
const MAX_STALE_RECHECKS = 3;

/** When each active membership on the list ends. */
function activeEnds(memberships: MyMembershipResponse[]) {
  return memberships.flatMap((membership) =>
    membership.status === "ACTIVE" && membership.expiresAt !== null
      ? [Date.parse(membership.expiresAt)]
      : [],
  );
}

/** The soonest of these times that is still after `after`, if any. */
function soonestAfter(times: number[], after: number) {
  let soonest: number | undefined;
  for (const time of times) {
    if (time > after && (soonest === undefined || time < soonest)) {
      soonest = time;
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
  // How many loads in a row said ACTIVE for a membership that had already ended
  const [staleLoads, setStaleLoads] = useState(0);

  const reload = useCallback(() => setAttempt((count) => count + 1), []);

  useEffect(() => {
    let cancelled = false;
    apiFetch("/me/memberships")
      .then((response) => response.json() as Promise<MyMembershipResponse[]>)
      .then((memberships) => {
        if (!cancelled) {
          const received = Date.now();
          const stale = activeEnds(memberships).some(
            (ends) => ends <= received,
          );
          setLoad({ state: "ready", memberships });
          setNow(received);
          setStaleLoads((count) => (stale ? count + 1 : 0));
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
    window.addEventListener("memberships-changed", reload);
    document.addEventListener("visibilitychange", refreshWhenVisible);
    return () => {
      window.removeEventListener("focus", refreshWhenVisible);
      window.removeEventListener("memberships-changed", reload);
      document.removeEventListener("visibilitychange", refreshWhenVisible);
    };
  }, [reload]);

  // Load again the moment an active membership ends, so an open page doesn't keep showing it as active
  useEffect(() => {
    if (load.state !== "ready") return;
    const current = Date.now();
    const ends = soonestAfter(activeEnds(load.memberships), current);
    if (ends === undefined || ends - current > MAX_TIMER_MS) return;
    const timer = setTimeout(reload, ends - current + EXPIRY_GRACE_MS);
    return () => clearTimeout(timer);
  }, [load, reload]);

  // The response arrived after a membership ended but still says ACTIVE: check again shortly, a few times only
  useEffect(() => {
    if (
      load.state !== "ready" ||
      staleLoads === 0 ||
      staleLoads > MAX_STALE_RECHECKS
    ) {
      return;
    }
    const timer = setTimeout(reload, EXPIRY_GRACE_MS);
    return () => clearTimeout(timer);
  }, [load, staleLoads, reload]);

  // Move the clock on when a membership enters the reminder window, so the warning appears on an open page
  useEffect(() => {
    if (load.state !== "ready") return;
    const boundary = soonestAfter(
      activeEnds(load.memberships).map((ends) => ends - REMINDER_WINDOW_MS),
      now,
    );
    if (boundary === undefined) return;
    const delay = Math.max(0, boundary - Date.now());
    if (delay > MAX_TIMER_MS) return;
    const timer = setTimeout(() => setNow(Date.now()), delay + EXPIRY_GRACE_MS);
    return () => clearTimeout(timer);
  }, [load, now]);

  return { load, now, reload };
}
