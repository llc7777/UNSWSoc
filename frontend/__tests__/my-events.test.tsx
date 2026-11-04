import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";
import { MyEvents } from "../src/components/events/MyEvents";

const fetchMock = vi.fn<typeof fetch>();
const DAY = 24 * 60 * 60 * 1000;
const iso = (days: number) => new Date(Date.now() + days * DAY).toISOString();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function mine(title: string, startsIn: number, overrides = {}) {
  return {
    eventId: title,
    societyId: "robotics-id",
    societyName: "UNSW Robotics Society",
    title,
    location: "Ainsworth J17",
    startsAt: iso(startsIn),
    endsAt: iso(startsIn + 0.1),
    status: "PUBLISHED",
    changedAt: null,
    registeredAt: iso(-5),
    ...overrides,
  };
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

test("lists registered events soonest first, and shows edits and cancellations", async () => {
  fetchMock.mockResolvedValue(
    json([
      mine("Hackathon", 10, { status: "CANCELLED", changedAt: iso(-1) }),
      mine("Build Night", 2, { changedAt: iso(-1) }),
      mine("Workshop", 5),
    ]),
  );
  render(<MyEvents />);

  expect(
    await screen.findByRole("heading", { name: "My events" }),
  ).toBeDefined();
  const rows = screen.getAllByRole("row").slice(1);
  expect(rows.map((row) => within(row).getByRole("link").textContent)).toEqual([
    "Build Night",
    "Workshop",
    "Hackathon",
  ]);
  expect(within(rows[0]).getByText(/^Updated /)).toBeDefined();
  expect(within(rows[1]).queryByText(/^Updated /)).toBeNull();
  expect(within(rows[2]).getByText("Cancelled")).toBeDefined();
  expect(within(rows[0]).getByRole("link").getAttribute("href")).toBe(
    "/societies/robotics-id/events/Build%20Night",
  );
});

test("an edit from before the student registered isn't called an update", async () => {
  fetchMock.mockResolvedValue(
    json([
      mine("Build Night", 2, { changedAt: iso(-6), registeredAt: iso(-5) }),
    ]),
  );
  render(<MyEvents />);

  await screen.findByRole("heading", { name: "My events" });
  expect(screen.queryByText(/^Updated /)).toBeNull();
});

test("a student with no events is shown where to find some", async () => {
  fetchMock.mockResolvedValue(json([]));
  render(<MyEvents />);

  expect(
    await screen.findByRole("heading", { name: "No events registered yet" }),
  ).toBeDefined();
  expect(
    screen.getByRole("link", { name: "Browse societies" }).getAttribute("href"),
  ).toBe("/societies");
});

test("a failed load says so", async () => {
  fetchMock.mockResolvedValue(new Response(null, { status: 500 }));
  render(<MyEvents />);

  expect(
    await screen.findByText(
      "We couldn't load your events. Refresh the page to try again.",
    ),
  ).toBeDefined();
});
