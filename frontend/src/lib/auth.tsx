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

export type AuthStatus = "loading" | "signed-in" | "signed-out" | "unavailable";

type AuthState = {
  me: MeResponse | null;
  status: AuthStatus;
  loading: boolean;
  /** Loads the user again and resolves to the status it ends up in. Never rejects. */
  refresh: () => Promise<AuthStatus>;
  forget: () => void;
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
    const response = await apiFetch("/auth/me", {
      signal: AbortSignal.timeout(10_000),
    });
    const body: unknown = await response.json();
    if (
      typeof body !== "object" ||
      body === null ||
      !("userId" in body) ||
      typeof body.userId !== "string"
    ) {
      throw new Error("Malformed /auth/me response");
    }
    return body as MeResponse;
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
  const [status, setStatus] = useState<AuthStatus>("loading");

  // Only a 401 signs the user out. Any other failure keeps the current user (if any) and marks
  // the backend unavailable, so the page is not thrown away.
  const load = useCallback(async (): Promise<AuthStatus> => {
    try {
      const user = await loadMe();
      const next = user === null ? "signed-out" : "signed-in";
      setMe(user);
      setStatus(next);
      return next;
    } catch {
      setStatus("unavailable");
      return "unavailable";
    }
  }, []);

  const refresh = useCallback(() => load(), [load]);

  const forget = useCallback(() => {
    setMe(null);
    setStatus("signed-out");
  }, []);

  const signOut = useCallback(async () => {
    await apiFetch("/auth/csrf");
    await apiFetch("/auth/logout", { method: "POST" });
    forget();
  }, [forget]);

  useEffect(() => {
    let cancelled = false;
    loadMe().then(
      (user) => {
        if (cancelled) return;
        setMe(user);
        setStatus(user === null ? "signed-out" : "signed-in");
      },
      () => {
        if (!cancelled) setStatus("unavailable");
      },
    );
    return () => {
      cancelled = true;
    };
  }, []);

  return (
    <AuthContext.Provider
      value={{
        me,
        status,
        loading: status === "loading",
        refresh,
        forget,
        signOut,
      }}
    >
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
