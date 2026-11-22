import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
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
  vi.useRealTimers();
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
      revokedAt: "2026-11-03T01:00:00Z",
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
  expect(screen.getAllByRole("link", { name: "Renewal options" })).toHaveLength(
    1,
  );
  expect(
    within(rows[0])
      .getByRole("link", { name: "Renewal options" })
      .getAttribute("href"),
  ).toBe("/memberships/chess-id/renew");
  expect(
    within(rows[2]).queryByRole("link", { name: "Renewal options" }),
  ).toBeNull();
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

test("tells a student when a membership was revoked, without any reason", async () => {
  backend([
    {
      societyId: "robotics-id",
      societyName: "UNSW Robotics Society",
      status: "REVOKED",
      joinedAt: "2026-03-01T00:00:00Z",
      expiresAt: "2026-12-31T12:59:59Z",
      revokedAt: "2026-11-03T01:00:00Z",
    },
  ]);
  render(<MyMemberships />);

  const banner = await screen.findByRole("alert");
  expect(banner.textContent).toContain(
    "Your UNSW Robotics Society membership was revoked on 3 Nov 2026.",
  );
  expect(banner.textContent).toContain("no longer works");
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

test("an ACTIVE answer that arrives after the expiry is checked again", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  let checks = 0;
  const membership = {
    societyId: "chess-id",
    societyName: "Chess Club",
    joinedAt: "2026-02-01T00:00:00Z",
    expiresAt: new Date(Date.now() - 1000).toISOString(),
  };
  fetchMock.mockImplementation(async () =>
    json([{ ...membership, status: checks++ === 0 ? "ACTIVE" : "EXPIRED" }]),
  );
  render(<MyMemberships />);

  expect(await screen.findByText("Active")).toBeDefined();
  await act(() => vi.advanceTimersByTimeAsync(1500));

  expect(await screen.findByText("Expired")).toBeDefined();
});

test("a backend that keeps answering ACTIVE after expiry is only rechecked a few times", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  fetchMock.mockImplementation(async () =>
    json([
      {
        societyId: "chess-id",
        societyName: "Chess Club",
        status: "ACTIVE",
        joinedAt: "2026-02-01T00:00:00Z",
        expiresAt: new Date(Date.now() - 60_000).toISOString(),
      },
    ]),
  );
  render(<MyMemberships />);

  await screen.findByText("Active");
  // One second at a time, so React runs its effects between rechecks
  for (let second = 0; second < 10; second++) {
    await act(() => vi.advanceTimersByTimeAsync(1000));
  }

  // The first load and three rechecks, then it stops
  expect(fetchMock).toHaveBeenCalledTimes(4);
});

test("an open dashboard shows the reminder once the 14-day window starts", async () => {
  vi.useFakeTimers({ shouldAdvanceTime: true });
  // 15 days before a 31 Dec expiry
  vi.setSystemTime(new Date("2026-12-16T12:59:59Z"));
  backend([
    {
      societyId: "chess-id",
      societyName: "Chess Club",
      status: "ACTIVE",
      joinedAt: "2026-02-01T00:00:00Z",
      expiresAt: "2026-12-31T12:59:59Z",
    },
  ]);
  render(<MyMemberships />);

  await screen.findByText("Chess Club");
  expect(screen.queryByText("A membership ends soon")).toBeNull();

  await act(() => vi.advanceTimersByTimeAsync(24 * 60 * 60 * 1000 + 2000));

  expect(screen.getByText("A membership ends soon")).toBeDefined();
  // Moving the clock alone: no extra request was needed
  expect(fetchMock).toHaveBeenCalledTimes(1);
});

test("shows no revocation banner when nothing is revoked", async () => {
  backend([
    {
      societyId: "chess-id",
      societyName: "Chess Club",
      status: "ACTIVE",
      joinedAt: "2026-02-01T00:00:00Z",
      expiresAt: "2026-12-31T12:59:59Z",
      revokedAt: null,
    },
  ]);
  render(<MyMemberships />);

  expect(await screen.findByText("Chess Club")).toBeDefined();
  expect(screen.queryByText(/was revoked/)).toBeNull();
});
