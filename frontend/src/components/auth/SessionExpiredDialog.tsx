"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/shared/Button";
import { Dialog } from "@/components/shared/Dialog";
import { SESSION_EXPIRED_EVENT } from "@/lib/api";
import { useAuth } from "@/lib/auth";

/**
 * Storyboard 6, inactivity timeout: when a request from a signed-in page finds that the session has
 * expired, this says so and sends the student back to sign in. The backend ends an idle session after
 * its own limit, so this only reacts to the server's answer.
 */
export function SessionExpiredDialog() {
  const router = useRouter();
  const { me, refresh } = useAuth();
  const [open, setOpen] = useState(false);
  const [minutes, setMinutes] = useState<number | undefined>();

  // Only a signed-in page has a session to lose
  const signedIn = me !== null;
  const timeout = me?.sessionTimeoutSeconds;
  useEffect(() => {
    if (!signedIn) return;
    function onExpired() {
      setMinutes(timeout ? Math.round(timeout / 60) : undefined);
      setOpen(true);
    }
    window.addEventListener(SESSION_EXPIRED_EVENT, onExpired);
    return () => window.removeEventListener(SESSION_EXPIRED_EVENT, onExpired);
  }, [signedIn, timeout]);

  // Either button ends here. The page forgets the user, and the landing page is where signed-out
  // visitors start (the shell sends them there too, so there is only one destination).
  async function leave() {
    setOpen(false);
    await refresh();
    router.replace("/");
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next) void leave();
      }}
      title="Session expired"
      description={
        minutes === undefined
          ? "You were signed out after a period of inactivity. Sign in again to continue."
          : `You were signed out after ${minutes} minutes of inactivity. Sign in again to continue.`
      }
      actions={
        <>
          <Button variant="outline" onClick={() => void leave()}>
            Close
          </Button>
          <Button onClick={() => void leave()}>Sign in again</Button>
        </>
      }
    />
  );
}
