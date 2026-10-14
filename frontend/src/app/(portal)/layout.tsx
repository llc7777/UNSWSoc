import { Suspense, type ReactNode } from "react";
import { AppShell } from "@/components/layout/AppShell";

// Every signed-in page lives in this group, so it gets the role-based header and the sign-in guard
export default function PortalLayout({ children }: { children: ReactNode }) {
  return (
    <Suspense>
      <AppShell>{children}</AppShell>
    </Suspense>
  );
}
