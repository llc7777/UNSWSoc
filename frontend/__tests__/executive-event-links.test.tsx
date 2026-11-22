import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { Dashboard } from "../src/components/dashboard/Dashboard";
import { AuthProvider } from "../src/lib/auth";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function backend(roles: string[], societies: unknown[]) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url.endsWith("/api/auth/me")) return json({ userId: "u-1", roles });
    if (url.endsWith("/api/executive/societies")) return json(societies);
    if (url.endsWith("/api/me/applications")) return json([]);
    if (url.endsWith("/api/me/memberships")) return json([]);
    return json({}, 404);
  });
}

function renderDashboard() {
  render(
    <AuthProvider>
      <Dashboard />
    </AuthProvider>,
  );
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

const society = (societyId: string, name: string) => ({
  societyId,
  name,
  pendingApplications: 0,
});

test("an executive of one society gets a Manage events link to that society's events", async () => {
  backend(
    ["STUDENT", "EXECUTIVE"],
    [society("robotics-id", "UNSW Robotics Society")],
  );
  renderDashboard();

  const link = await screen.findByRole("link", { name: "Manage events" });
  expect(link.getAttribute("href")).toBe("/my-society/robotics-id/events");
});

test("an executive of several societies gets one link per society, named after it", async () => {
  backend(
    ["STUDENT", "EXECUTIVE"],
    [
      society("robotics-id", "UNSW Robotics Society"),
      society("chess-id", "Chess Club"),
    ],
  );
  renderDashboard();

  const chess = await screen.findByRole("link", { name: "Chess Club events" });
  const robotics = screen.getByRole("link", {
    name: "UNSW Robotics Society events",
  });
  expect(chess.getAttribute("href")).toBe("/my-society/chess-id/events");
  expect(robotics.getAttribute("href")).toBe("/my-society/robotics-id/events");
  expect(screen.queryByRole("link", { name: "Manage events" })).toBeNull();
});

test("a student who runs no society gets no events link and nothing is asked", async () => {
  backend(["STUDENT"], []);
  renderDashboard();

  await screen.findByRole("heading", { name: "Welcome back" });
  expect(screen.queryByRole("link", { name: /events/i })).toBeNull();
  expect(
    fetchMock.mock.calls.some(([input]) =>
      String(input).endsWith("/api/executive/societies"),
    ),
  ).toBe(false);
});
