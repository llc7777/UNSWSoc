"use client";

import { useEffect, useState } from "react";
import { useRouter } from "next/navigation";
import { Button } from "@/components/shared/Button";
import { Dialog } from "@/components/shared/Dialog";
import { ACCOUNT_SUSPENDED_EVENT } from "@/lib/api";
import { useAuth } from "@/lib/auth";

/**
 * An administrator suspended the account while the student was signed in. The server ended the session
 * and answered ACCOUNT_SUSPENDED to whatever the page asked next, so any page can find out. The page
 * forgets the user at once (the shell then sends them to the landing page), and this dialog, mounted
 * above the shell, stays open there to say why.
 */
export function AccountSuspendedDialog() {
  const router = useRouter();
  const { me, refresh } = useAuth();
  const [open, setOpen] = useState(false);

  // Only a signed-in page has a session to lose
  const signedIn = me !== null;

  useEffect(() => {
    if (!signedIn) return;
    function onSuspended() {
      setOpen(true);
      void refresh();
    }
    window.addEventListener(ACCOUNT_SUSPENDED_EVENT, onSuspended);
    return () =>
      window.removeEventListener(ACCOUNT_SUSPENDED_EVENT, onSuspended);
  }, [signedIn, refresh]);

  function leave() {
    setOpen(false);
    router.replace("/");
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next) leave();
      }}
      title="Account suspended"
      description="This account has been suspended and you have been signed out. Contact an administrator."
      actions={<Button onClick={leave}>Close</Button>}
    />
  );
}
