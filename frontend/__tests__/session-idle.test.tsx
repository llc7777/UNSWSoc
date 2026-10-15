import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { act, cleanup, render, screen } from "@testing-library/react";
import { SessionExpiredDialog } from "../src/components/auth/SessionExpiredDialog";
import { apiFetch } from "../src/lib/api";
import { AuthProvider, useAuth } from "../src/lib/auth";

// The dialog appearing by itself once the idle limit has passed, with nothing counting down and
// without the page calling the server early (any call would restart the server's idle clock).

const replace = vi.fn();
vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();
let meStatus: "valid" | "expired" | "signed-out";
let me: object;
let meCalls: number;

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

beforeEach(() => {
  vi.useFakeTimers({ now: new Date("2026-10-15T09:00:00Z") });
  vi.stubGlobal("fetch", fetchMock);
  meStatus = "valid";
  me = { userId: "u-1", roles: ["STUDENT"], sessionTimeoutSeconds: 120 };
  meCalls = 0;
  fetchMock.mockImplementation(async (input) => {
    if (String(input).endsWith("/api/auth/me")) {
      meCalls++;
      if (meStatus === "valid") return json(me);
      return meStatus === "expired"
        ? json({ status: 401, code: "SESSION_EXPIRED" }, 401)
        : json({ status: 401, code: "UNAUTHENTICATED" }, 401);
    }
    return json([]);
  });
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  replace.mockReset();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

function Probe() {
  const { me: user } = useAuth();
  return <p>{user === null ? "signed out" : "signed in"}</p>;
}

async function mount() {
  render(
    <AuthProvider>
      <Probe />
      <SessionExpiredDialog />
    </AuthProvider>,
  );
  await wait(0);
  expect(screen.getByText("signed in")).toBeDefined();
}

async function wait(ms: number) {
  await act(async () => {
    await vi.advanceTimersByTimeAsync(ms);
  });
}

const dialog = () => screen.queryByRole("dialog");

test("shows the dialog by itself once the idle limit has passed", async () => {
  await mount();
  meStatus = "expired";

  await wait(121_000); // just inside the limit: nothing yet
  expect(dialog()).toBeNull();

  await wait(3_000);
  expect(dialog()).not.toBeNull();
  expect(screen.getByText("Session expired")).toBeDefined();
  expect(
    screen.getByText(
      "You were signed out after 2 minutes of inactivity. Sign in again to continue.",
    ),
  ).toBeDefined();
});

test("never asks the server before the limit", async () => {
  await mount();
  expect(meCalls).toBe(1); // the sign-in check on load

  await wait(100_000);

  expect(meCalls).toBe(1);
  expect(dialog()).toBeNull();
});

test("a request from the page moves the deadline", async () => {
  await mount();
  meStatus = "expired";

  await wait(60_000);
  await act(async () => {
    await apiFetch("/societies"); // activity at 60s
  });
  await wait(65_000); // 125s: past the original deadline
  expect(meCalls).toBe(1);
  expect(dialog()).toBeNull();

  await wait(60_000); // 185s: past 60s + 122s
  expect(dialog()).not.toBeNull();
});

test("a session kept alive elsewhere is left alone and checked again a full limit later", async () => {
  await mount(); // the server keeps saying valid, as if another tab is active

  await wait(123_000);
  expect(meCalls).toBe(2);
  expect(dialog()).toBeNull();

  await wait(100_000);
  expect(meCalls).toBe(2); // that check counted as activity, so no sooner

  await wait(25_000);
  expect(meCalls).toBe(3);
  expect(dialog()).toBeNull();
});

test("does not guess when the backend does not say how long a session lasts", async () => {
  me = { userId: "u-1", roles: ["STUDENT"] };
  await mount();

  await wait(10 * 60_000);

  expect(meCalls).toBe(1);
  expect(dialog()).toBeNull();
});

test("signed out in another tab is not shown as an expiry", async () => {
  await mount();
  meStatus = "signed-out";

  await wait(123_000);

  expect(dialog()).toBeNull();
  expect(screen.getByText("signed out")).toBeDefined();
});

test("checks as soon as the tab is visible again after the machine slept", async () => {
  await mount();
  meStatus = "expired";

  // The clock jumped (laptop asleep) without any timer firing
  vi.setSystemTime(new Date("2026-10-15T09:30:00Z"));
  await act(async () => {
    document.dispatchEvent(new Event("visibilitychange"));
    await vi.advanceTimersByTimeAsync(0);
  });

  expect(dialog()).not.toBeNull();
});

test("says 1 minute, not 1 minutes", async () => {
  me = { userId: "u-1", roles: ["STUDENT"], sessionTimeoutSeconds: 60 };
  await mount();
  meStatus = "expired";

  await wait(63_000);

  expect(
    screen.getByText(
      "You were signed out after 1 minute of inactivity. Sign in again to continue.",
    ),
  ).toBeDefined();
});

test("shows nothing counting down while the session is alive", async () => {
  await mount();

  await wait(60_000);

  expect(dialog()).toBeNull();
  expect(screen.queryByText(/expires in|remaining|countdown/i)).toBeNull();
});
