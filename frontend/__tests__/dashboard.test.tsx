import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";
import { Dashboard } from "../src/components/dashboard/Dashboard";
import { AuthProvider } from "../src/lib/auth";

vi.mock("next/navigation", () => ({
  useRouter: () => ({ replace: vi.fn(), push: vi.fn() }),
  usePathname: () => "/dashboard",
}));

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function backend(applications: unknown) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url.endsWith("/api/auth/me")) {
      return json({ userId: "u-1", roles: ["STUDENT"] });
    }
    if (url.endsWith("/api/me/applications")) {
      return applications instanceof Response
        ? applications
        : json(applications);
    }
    if (url.endsWith("/api/me/memberships")) {
      return json([]);
    }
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

test("lists each application with its date and status, newest first", async () => {
  backend([
    {
      id: "a-1",
      societyId: "chess-id",
      societyName: "Chess Club",
      status: "REJECTED",
      appliedAt: "2026-09-12T03:00:00Z",
    },
    {
      id: "a-2",
      societyId: "robotics-id",
      societyName: "UNSW Robotics Society",
      status: "PENDING",
      appliedAt: "2026-10-02T03:00:00Z",
    },
    {
      id: "a-3",
      societyId: "film-id",
      societyName: "Film Society",
      status: "APPROVED",
      appliedAt: "2026-09-30T03:00:00Z",
    },
  ]);
  renderDashboard();

  expect(
    await screen.findByRole("heading", { name: "My applications" }),
  ).toBeDefined();
  const rows = screen.getAllByRole("row").slice(1);
  expect(
    rows.map((row) => within(row).getAllByRole("cell")[0].textContent),
  ).toEqual(["UNSW Robotics Society", "Film Society", "Chess Club"]);
  expect(within(rows[0]).getByText("2 Oct 2026")).toBeDefined();
  expect(within(rows[0]).getByText("Pending")).toBeDefined();
  expect(within(rows[1]).getByText("Approved")).toBeDefined();
  expect(within(rows[2]).getByText("Rejected")).toBeDefined();
});

test("shows the empty state when there are no applications", async () => {
  backend([]);
  renderDashboard();

  expect(
    await screen.findByRole("heading", { name: "No applications yet" }),
  ).toBeDefined();
});

test("says so when applications can't be loaded", async () => {
  backend(json({ status: 500 }, 500));
  renderDashboard();

  expect(
    await screen.findByText(
      "We couldn't load your applications. Refresh the page to try again.",
    ),
  ).toBeDefined();
});
