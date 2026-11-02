import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { MyMemberships } from "../src/components/dashboard/MyMemberships";

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function backend(memberships: unknown) {
  fetchMock.mockImplementation(async (input) =>
    String(input).endsWith("/api/me/memberships")
      ? memberships instanceof Response
        ? memberships
        : json(memberships)
      : json({}, 404),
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

test("lists each membership with its expiry and current status", async () => {
  backend([
    {
      societyId: "chess-id",
      societyName: "Chess Club",
      status: "ACTIVE",
      joinedAt: "2026-02-01T00:00:00Z",
      expiresAt: "2026-12-31T12:59:59Z",
    },
    {
      societyId: "film-id",
      societyName: "Film Society",
      status: "EXPIRED",
      joinedAt: "2025-02-01T00:00:00Z",
      expiresAt: "2025-12-31T12:59:59Z",
    },
    {
      societyId: "robotics-id",
      societyName: "UNSW Robotics Society",
      status: "REVOKED",
      joinedAt: "2026-03-01T00:00:00Z",
      expiresAt: null,
    },
  ]);
  render(<MyMemberships />);

  expect(await screen.findByText("Chess Club")).toBeDefined();
  const rows = screen.getAllByRole("row").slice(1);
  expect(within(rows[0]).getByText("31 Dec 2026")).toBeDefined();
  expect(within(rows[0]).getByText("Active")).toBeDefined();
  expect(within(rows[1]).getByText("Expired")).toBeDefined();
  expect(within(rows[2]).getByText("No expiry")).toBeDefined();
  expect(within(rows[2]).getByText("Revoked")).toBeDefined();
});

test("shows the empty state when the student has no memberships", async () => {
  backend([]);
  render(<MyMemberships />);

  expect(
    await screen.findByText("You aren't a member of any society yet."),
  ).toBeDefined();
});

test("a failed load can be retried", async () => {
  let checks = 0;
  fetchMock.mockImplementation(async () =>
    checks++ === 0 ? json({ status: 500 }, 500) : json([]),
  );
  render(<MyMemberships />);

  expect(
    await screen.findByText("We couldn't load your memberships."),
  ).toBeDefined();
  fireEvent.click(screen.getByRole("button", { name: "Try again" }));

  expect(
    await screen.findByText("You aren't a member of any society yet."),
  ).toBeDefined();
});

test("an open dashboard drops the reminder once the membership ends", async () => {
  let checks = 0;
  const active = {
    societyId: "chess-id",
    societyName: "Chess Club",
    joinedAt: "2026-02-01T00:00:00Z",
  };
  fetchMock.mockImplementation(async () =>
    checks++ === 0
      ? json([
          {
            ...active,
            status: "ACTIVE",
            expiresAt: new Date(Date.now() + 200).toISOString(),
          },
        ])
      : json([
          { ...active, status: "EXPIRED", expiresAt: "2026-11-02T00:00:00Z" },
        ]),
  );
  render(<MyMemberships />);

  expect(await screen.findByText("A membership ends soon")).toBeDefined();
  expect(
    await screen.findByText("Expired", {}, { timeout: 3000 }),
  ).toBeDefined();
  expect(screen.queryByText("A membership ends soon")).toBeNull();
});
