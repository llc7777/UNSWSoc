"use client";

import type { ReactNode } from "react";
import { AccessDenied } from "@/components/layout/AccessDenied";
import { useAuth } from "@/lib/auth";
import type { RoleName } from "@/lib/types";

/** Shows children only to users holding one of the roles. The backend still enforces it. */
export function RoleGate({
  allow,
  children,
}: {
  allow: RoleName[];
  children: ReactNode;
}) {
  const { me } = useAuth();
  if (me === null) {
    return null;
  }
  if (!me.roles.some((role) => allow.includes(role))) {
    return <AccessDenied />;
  }
  return <>{children}</>;
}
