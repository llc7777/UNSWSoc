"use client";

import { useEffect, type ReactNode } from "react";
import { useRouter } from "next/navigation";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Footer } from "@/components/shared/Footer";
import { Header } from "@/components/shared/Header";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { headerRoleFor, roleLabelFor, useAuth } from "@/lib/auth";
import type { RoleName } from "@/lib/types";

type AppShellProps = {
  children: ReactNode;
  /** Roles allowed to see the page. Leave out for any signed-in user. */
  allow?: RoleName[];
};

/** Signed-in layout: role-based header, footer, and a redirect to /sign-in when signed out. */
export function AppShell({ children, allow }: AppShellProps) {
  const { me, loading, signOut } = useAuth();
  const router = useRouter();

  useEffect(() => {
    if (!loading && me === null) {
      router.replace("/sign-in");
    }
  }, [loading, me, router]);

  if (loading || me === null) {
    return (
      <div className="flex min-h-screen items-center justify-center">
        <StatusIcon variant="loading" className="size-14" />
      </div>
    );
  }

  const allowed =
    allow === undefined || me.roles.some((role) => allow.includes(role));

  async function handleSignOut() {
    await signOut();
    router.replace("/sign-in");
  }

  return (
    <div className="flex min-h-screen flex-col">
      <Header
        role={headerRoleFor(me.roles)}
        menu={
          <div className="flex items-center gap-3">
            <span className="rounded-full bg-grey-background px-4 py-2 text-subheadline">
              {roleLabelFor(me.roles)}
            </span>
            <Button variant="outline" onClick={handleSignOut}>
              Sign out
            </Button>
          </div>
        }
      />
      <div className="flex flex-1 flex-col">
        {allowed ? (
          children
        ) : (
          <main className="mx-auto w-full max-w-5xl px-8 py-8">
            <AlertBanner
              variant="error"
              title="You don't have access to this page"
            >
              Ask an admin if you think this is a mistake.
            </AlertBanner>
          </main>
        )}
      </div>
      <Footer />
    </div>
  );
}
