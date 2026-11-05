"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/shared/Button";
import { Dialog } from "@/components/shared/Dialog";
import {
  ACCOUNT_SUSPENDED_EVENT,
  ApiError,
  SESSION_EXPIRED_EVENT,
  apiFetch,
  lastApiContact,
} from "@/lib/api";
import { useAuth } from "@/lib/auth";
import { idleMinutes, minutesLabel } from "@/lib/session";

// Looks a little after the limit, so the server has certainly expired the session by then
const CHECK_MARGIN_MS = 2000;
// After a failed check (network blip), look again soon
const RETRY_MS = 15_000;

/**
 * Storyboard 6, inactivity timeout. Shows "Session expired" and sends the student back to the landing
 * page, in two ways:
 * - A request from the page finds the session expired (SESSION_EXPIRED), or
 * - The session's idle limit passes with no requests: the page then asks the server once, so the
 *   dialog appears on its own instead of waiting for the student to click something.
 *
 * Nothing is shown counting down, and the page never polls: any request would restart the server's
 * idle clock, so it only looks once, just after the limit, and again only if the session was kept alive
 * meanwhile (for example by another tab).
 */
export function SessionExpiredDialog() {
  const router = useRouter();
  const { me, forget } = useAuth();
  const [open, setOpen] = useState(false);
  const [minutes, setMinutes] = useState<number | undefined>();

  // Only a signed-in page has a session to lose
  const signedIn = me !== null;
  const timeout = me?.sessionTimeoutSeconds;

  // A request from the page found the session expired
  useEffect(() => {
    if (!signedIn) return;
    function onExpired() {
      setMinutes(idleMinutes(timeout));
      setOpen(true);
    }
    window.addEventListener(SESSION_EXPIRED_EVENT, onExpired);
    return () => window.removeEventListener(SESSION_EXPIRED_EVENT, onExpired);
  }, [signedIn, timeout]);

  // The idle limit passed without any request: ask the server once
  useEffect(() => {
    // Without a known limit (an older backend) only the reactive path above applies
    if (!signedIn || open || timeout === undefined || timeout <= 0) return;
    const seconds = timeout;
    const limitMs = seconds * 1000 + CHECK_MARGIN_MS;
    let timer: ReturnType<typeof setTimeout> | undefined;
    let cancelled = false;

    function schedule(ms: number) {
      clearTimeout(timer);
      timer = setTimeout(() => void check(), ms);
    }

    async function check() {
      // Requests since we scheduled (this page's or another's) moved the deadline
      const remaining = lastApiContact() + limitMs - Date.now();
      if (remaining > 0) {
        schedule(remaining);
        return;
      }
      try {
        // Still valid: this request counted as activity, so the clock starts again from now
        await apiFetch("/auth/me");
        if (!cancelled) schedule(limitMs);
      } catch (error) {
        if (cancelled) return;
        if (error instanceof ApiError && error.status === 401) {
          if (error.code === "SESSION_EXPIRED") {
            setMinutes(idleMinutes(seconds));
            setOpen(true);
          } else if (error.code === "ACCOUNT_SUSPENDED") {
            window.dispatchEvent(new Event(ACCOUNT_SUSPENDED_EVENT));
          } else {
            // Signed out somewhere else. The 401 already confirms it, so forget the user directly
            // (refresh() would keep them if /auth/me then failed), and the shell sends them away
            forget();
          }
        } else {
          schedule(RETRY_MS);
        }
      }
    }

    // A laptop that slept, or a background tab, fires late: look as soon as the tab is back
    function onVisible() {
      if (document.visibilityState === "visible") schedule(0);
    }

    schedule(Math.max(0, lastApiContact() + limitMs - Date.now()));
    document.addEventListener("visibilitychange", onVisible);
    return () => {
      cancelled = true;
      clearTimeout(timer);
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [signedIn, open, timeout, forget]);

  // Either button ends here. The server already said the session expired, so the page forgets the
  // user directly: refresh() keeps the cached user when /auth/me fails (an outage), which would leave
  // the page signed in and send Landing straight back to /dashboard. The landing page is where
  // signed-out visitors start (the shell sends them there too, so there is only one destination).
  function leave() {
    setOpen(false);
    forget();
    router.replace("/");
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next) leave();
      }}
      title="Session expired"
      description={
        minutes === undefined
          ? "You were signed out after a period of inactivity. Sign in again to continue."
          : `You were signed out after ${minutesLabel(minutes)} of inactivity. Sign in again to continue.`
      }
      actions={
        <>
          <Button variant="outline" onClick={leave}>
            Close
          </Button>
          <Button onClick={leave}>Sign in again</Button>
        </>
      }
    />
  );
}
