import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { Dashboard } from "../src/components/dashboard/Dashboard";
import { AuthProvider } from "../src/lib/auth";
import { idleMinutes, minutesLabel } from "../src/lib/session";

// The session length is shown in three places (profile menu, dashboard note, expiry dialog). They all
// take it from lib/session.ts, so they cannot disagree.

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/dashboard",
}));

test.each([
  [1800, 30],
  [120, 2],
  [60, 1],
  [90, 2],
  [20, 1], // never "0 minutes"
])("%i seconds is %i minutes", (seconds, minutes) => {
  expect(idleMinutes(seconds)).toBe(minutes);
});

test.each([undefined, 0, -5])("%s means the backend did not say", (seconds) => {
  expect(idleMinutes(seconds)).toBeUndefined();
});

test("says minute for one and minutes otherwise", () => {
  expect(minutesLabel(1)).toBe("1 minute");
  expect(minutesLabel(30)).toBe("30 minutes");
});

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

function renderDashboard(me: object) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    const body = url.endsWith("/api/auth/me") ? me : [];
    return new Response(JSON.stringify(body), {
      headers: { "Content-Type": "application/json" },
    });
  });
  render(
    <AuthProvider>
      <Dashboard />
    </AuthProvider>,
  );
}

test("the dashboard note uses the session length the backend reports", async () => {
  renderDashboard({
    userId: "u",
    roles: ["STUDENT"],
    sessionTimeoutSeconds: 120,
  });

  expect(
    await screen.findByText(
      "Session: you will be signed out after 2 minutes of inactivity.",
    ),
  ).toBeDefined();
});

test("the dashboard note says 1 minute for a one minute limit", async () => {
  renderDashboard({
    userId: "u",
    roles: ["STUDENT"],
    sessionTimeoutSeconds: 60,
  });

  expect(
    await screen.findByText(
      "Session: you will be signed out after 1 minute of inactivity.",
    ),
  ).toBeDefined();
});

test("a backend that does not say how long keeps the 30 minute note", async () => {
  renderDashboard({ userId: "u", roles: ["STUDENT"] });

  expect(
    await screen.findByText(
      "Session: you will be signed out after 30 minutes of inactivity.",
    ),
  ).toBeDefined();
});
