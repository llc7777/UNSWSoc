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

test("lists registered events soonest first by date, each with its status", async () => {
  fetchMock.mockResolvedValue(
    json([
      mine("Film Night: Alien", 10, {
        societyName: "Film Society",
        status: "CANCELLED",
        changedAt: iso(-1),
      }),
      mine("Robotics Build Night", 2, { changedAt: iso(-1) }),
      mine("Workshop", 5),
    ]),
  );
  render(<MyEvents />);

  expect(
    await screen.findByRole("heading", { name: "My events" }),
  ).toBeDefined();
  expect(
    screen.getByText("Your registrations and any changes to them."),
  ).toBeDefined();
  const rows = screen.getAllByRole("row").slice(1);
  expect(rows.map((row) => within(row).getByRole("link").textContent)).toEqual([
    "Robotics Build Night",
    "Workshop",
    "Film Night: Alien",
  ]);
  expect(within(rows[0]).getByText("Updated")).toBeDefined();
  expect(within(rows[1]).getByText("Registered")).toBeDefined();
  expect(within(rows[2]).getByText("Cancelled")).toBeDefined();
  expect(within(rows[0]).getByRole("link").getAttribute("href")).toBe(
    "/societies/robotics-id/events/Robotics%20Build%20Night",
  );
});

test("a change made after registering gets a banner saying what the event is now", async () => {
  fetchMock.mockResolvedValue(
    json([
      mine("Robotics Build Night", 2, {
        startsAt: "2026-10-17T07:00:00Z",
        endsAt: "2099-10-17T10:00:00Z",
        changedAt: iso(-1),
      }),
    ]),
  );
  render(<MyEvents />);

  expect(
    await screen.findByText("Robotics Build Night has changed"),
  ).toBeDefined();
  expect(
    screen.getByText(
      "Now Sat 17 Oct 2026, 6:00 pm at Ainsworth J17. Updated by UNSW Robotics Society.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Sat 17 Oct")).toBeDefined();
});

test("a cancelled event gets a banner saying the registration is gone", async () => {
  fetchMock.mockResolvedValue(
    json([
      mine("Film Night: Alien", 3, {
        societyName: "Film Society",
        status: "CANCELLED",
        changedAt: iso(-1),
      }),
    ]),
  );
  render(<MyEvents />);

  expect(
    await screen.findByText("Film Night: Alien was cancelled"),
  ).toBeDefined();
  expect(
    screen.getByText(
      "Film Society cancelled this event. Your registration has been removed.",
    ),
  ).toBeDefined();
});

test("an edit from before the student registered gets no banner and stays Registered", async () => {
  fetchMock.mockResolvedValue(
    json([
      mine("Build Night", 2, { changedAt: iso(-6), registeredAt: iso(-5) }),
    ]),
  );
  render(<MyEvents />);

  await screen.findByRole("heading", { name: "My events" });
  expect(screen.queryByText("Build Night has changed")).toBeNull();
  expect(screen.getByText("Registered")).toBeDefined();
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

test("coming from registering shows a toast for that event and tidies the address", async () => {
  window.history.replaceState(
    null,
    "",
    "/dashboard?registered=Robotics%20Build%20Night",
  );
  fetchMock.mockResolvedValue(json([mine("Robotics Build Night", 2)]));
  render(<MyEvents />);

  expect(
    await screen.findByText("Registered for Robotics Build Night"),
  ).toBeDefined();
  expect(window.location.search).toBe("");
  expect(screen.getByText("Registered")).toBeDefined();
});

test("an id that isn't one of the student's registrations shows no toast", async () => {
  window.history.replaceState(null, "", "/dashboard?registered=someone-elses");
  fetchMock.mockResolvedValue(json([mine("Robotics Build Night", 2)]));
  render(<MyEvents />);

  await screen.findByRole("heading", { name: "My events" });
  expect(screen.queryByText(/^Registered for /)).toBeNull();
  expect(window.location.search).toBe("");
});
