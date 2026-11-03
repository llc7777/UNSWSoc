"use client";

import { useEffect, useRef, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { SessionExpiredDialog } from "@/components/auth/SessionExpiredDialog";
import { AccessDenied } from "@/components/layout/AccessDenied";
import { ChooseDisplayName } from "@/components/profile/ChooseDisplayName";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";
import { ProfileMenu } from "@/components/shared/ProfileMenu";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { headerRoleFor, roleLabelFor, useAuth } from "@/lib/auth";
import { idleMinutes } from "@/lib/session";
import type { RoleName } from "@/lib/types";
import { StatusPanel } from "@/components/auth/StatusPanel";
import { Button } from "@/components/shared/Button";

type AppShellProps = {
  children: ReactNode;
  /** Roles allowed to see the page. Leave out for any signed-in user. */
  allow?: RoleName[];
};

/** Signed-in layout: role-based header, footer, and a redirect to the landing page (/) when signed out. */
export function AppShell({ children, allow }: AppShellProps) {
  const { me, status, refresh, signOut } = useAuth();
  const router = useRouter();
  // Set while signing out, so the redirect below to /signed-out is not overridden by the one to the landing page
  const signingOut = useRef(false);

  useEffect(() => {
    // H18CBANANA-57: only a confirmed 401 sends the user away; an unreachable backend does not
    if (status === "signed-out" && !signingOut.current) {
      router.replace("/");
    }
  }, [status, router]);


  if (me === null) {
    if (status === "unavailable") {
      return (
        <div className="flex min-h-screen items-center justify-center px-4">
          <StatusPanel
            variant="error"
            title="Can't reach UNSWSoc right now"
            message="Check your connection and try again."
            action={<Button onClick={() => void refresh()}>Try again</Button>}
          />
        </div>
      );
    }
    return (
      <div className="flex min-h-screen items-center justify-center">
        <StatusIcon variant="loading" className="size-14" />
      </div>
    );
  }

  const allowed =
    allow === undefined || me.roles.some((role) => allow.includes(role));

  async function handleSignOut() {
    signingOut.current = true;
    try {
      await signOut();
      router.replace("/signed-out");
    } catch {
      signingOut.current = false;
    }
  }

  const roleLabel = roleLabelFor(me.roles);
  const sessionMinutes = idleMinutes(me.sessionTimeoutSeconds);

  return (
    <div className="flex min-h-screen flex-col">
      <Header
        role={headerRoleFor(me.roles)}
        user={
          me.displayName === undefined
            ? undefined
            : { name: me.displayName, roleLabel }
        }
        menu={
          <ProfileMenu
            name={me.displayName ?? roleLabel}
            badge={
              me.roles.includes("STUDENT") ? "Verified student" : roleLabel
            }
            sessionMinutes={sessionMinutes}
            onSignOut={handleSignOut}
          />
        }
      />
      <div className="flex flex-1 flex-col">
        {me.displayNameRequired === true ? (
          // H18CBANANA-53: a new account picks a name before using any page
          <ChooseDisplayName />
        ) : allowed ? (
          children
        ) : (
          <main className="mx-auto w-full max-w-5xl px-8 py-8">
            <AccessDenied />
          </main>
        )}
      </div>
      <Footer />
      <SessionExpiredDialog />
    </div>
  );
}
