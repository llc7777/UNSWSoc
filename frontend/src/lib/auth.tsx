"use client";

import {
  createContext,
  useCallback,
  useContext,
  useEffect,
  useState,
  type ReactNode,
} from "react";
import type { HeaderRole } from "@/components/shared/Header";
import { ApiError, apiFetch } from "@/lib/api";
import type { MeResponse, RoleName } from "@/lib/types";

type AuthState = {
  me: MeResponse | null;
  loading: boolean;
  refresh: () => Promise<MeResponse | null>;
  signOut: () => Promise<void>;
};

const AuthContext = createContext<AuthState | null>(null);

/** The highest role picks the nav tabs (navByRole in Header.tsx). */
export function headerRoleFor(roles: RoleName[]): HeaderRole {
  if (roles.includes("ADMIN")) {
    return "admin";
  }
  if (roles.includes("EXECUTIVE")) {
    return "executive";
  }
  return "student";
}

const ROLE_LABELS: Record<Exclude<HeaderRole, "signed-out">, string> = {
  admin: "Admin",
  executive: "Executive",
  student: "Student",
};

export function roleLabelFor(roles: RoleName[]) {
  return ROLE_LABELS[headerRoleFor(roles) as Exclude<HeaderRole, "signed-out">];
}

// null when nobody is signed in (401)
async function loadMe(): Promise<MeResponse | null> {
  try {
    const response = await apiFetch("/auth/me");
    return (await response.json()) as MeResponse;
  } catch (error) {
    if (error instanceof ApiError && error.status === 401) {
      return null;
    }
    throw error;
  }
}

/** Loads the signed-in user (GET /auth/me) and shares it with every page. */
export function AuthProvider({ children }: { children: ReactNode }) {
  const [me, setMe] = useState<MeResponse | null>(null);
  const [loading, setLoading] = useState(true);

  const refresh = useCallback(async () => {
    const user = await loadMe().catch(() => null);
    setMe(user);
    setLoading(false);
    return user;
  }, []);

  const signOut = useCallback(async () => {
    await apiFetch("/auth/csrf");
    await apiFetch("/auth/logout", { method: "POST" });
    setMe(null);
  }, []);

  useEffect(() => {
    let cancelled = false;
    loadMe()
      .catch(() => null)
      .then((user) => {
        if (!cancelled) {
          setMe(user);
          setLoading(false);
        }
      });
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <AuthContext.Provider value={{ me, loading, refresh, signOut }}>
      {children}
    </AuthContext.Provider>
  );
}

export function useAuth() {
  const auth = useContext(AuthContext);
  if (auth === null) {
    throw new Error("useAuth must be used inside AuthProvider");
  }
  return auth;
}
