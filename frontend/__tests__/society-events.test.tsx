import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { SocietyEvents } from "../src/components/events/SocietyEvents";

const SOCIETY = "society-1";
const EVENTS = `/api/societies/${SOCIETY}/events`;
const MINE = [
  { societyId: SOCIETY, name: "UNSW Robotics Society", pendingApplications: 0 },
];
const DAY = 24 * 60 * 60 * 1000;
const iso = (offsetDays: number) =>
  new Date(Date.now() + offsetDays * DAY).toISOString();

function event(
  title: string,
  startsIn: number,
  endsIn: number,
  status = "PUBLISHED",
) {
  return {
    eventId: title,
    societyId: SOCIETY,
    title,
    location: "Ainsworth J17, Room 203",
    startsAt: iso(startsIn),
    endsAt: iso(endsIn),
    capacity: 40,
    eligibility: "MEMBERS_ONLY",
    status,
    registeredCount: 12,
    changedAt: null,
  };
}

const fetchMock = vi.fn<typeof fetch>();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function backend({
  events = [] as unknown[] | Response,
  mine = MINE as unknown[],
}) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url === "/api/executive/societies") return json(mine);
    if (url === EVENTS)
      return events instanceof Response ? events : json(events);
    return new Response(null, { status: 404 });
  });
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

const titles = () =>
  screen
    .getAllByRole("row")
    .slice(1)
    .map((row) => within(row).getAllByRole("cell")[0].textContent);

test("Active lists upcoming and current events, soonest first, with their details", async () => {
  backend({
    events: [
      event("Hackathon", 10, 11),
      event("Build Night", 2, 2.1),
      event("Workshop", -0.05, 0.05),
      event("Old social", -10, -9.9),
    ],
  });

  render(<SocietyEvents societyId={SOCIETY} />);

  await screen.findAllByRole("row");
  expect(titles()).toEqual(["Workshop", "Build Night", "Hackathon"]);
  const rows = screen.getAllByRole("row");
  expect(within(rows[1]).getByText("Happening now")).toBeDefined();
  expect(within(rows[2]).getByText("Upcoming")).toBeDefined();
  expect(within(rows[2]).getByText("12 / 40")).toBeDefined();
  expect(within(rows[2]).getByText("Members only")).toBeDefined();
  const activeTab = screen.getByRole("button", { name: /^Active/ });
  expect(activeTab.getAttribute("aria-pressed")).toBe("true");
  expect(activeTab.textContent).toBe("Active3");
});

test("History keeps ended and cancelled events, most recent first", async () => {
  backend({
    events: [
      event("Old social", -30, -29.9),
      event("Called off", 5, 5.1, "CANCELLED"),
      event("Last week", -7, -6.9),
      event("Build Night", 2, 2.1),
    ],
  });
  render(<SocietyEvents societyId={SOCIETY} />);
  await screen.findAllByRole("row");

  const historyTab = screen.getByRole("button", { name: /^History/ });
  expect(historyTab.textContent).toBe("History3");
  fireEvent.click(historyTab);

  expect(titles()).toEqual(["Called off", "Last week", "Old social"]);
  const rows = screen.getAllByRole("row");
  expect(within(rows[1]).getByText("Cancelled")).toBeDefined();
  expect(within(rows[2]).getByText("Ended")).toBeDefined();
});

test("Create event goes to the create page", async () => {
  backend({});
  render(<SocietyEvents societyId={SOCIETY} />);

  const link = await screen.findByRole("link", { name: "Create event" });
  expect(link.getAttribute("href")).toBe(`/my-society/${SOCIETY}/events/new`);
});

test("each empty tab says what belongs there", async () => {
  backend({});
  render(<SocietyEvents societyId={SOCIETY} />);

  expect(await screen.findByText("No active events")).toBeDefined();
  fireEvent.click(screen.getByRole("button", { name: /^History/ }));
  expect(screen.getByText("No past events yet")).toBeDefined();
});

test("someone who doesn't run the society sees access denied", async () => {
  backend({ mine: [] });
  render(<SocietyEvents societyId={SOCIETY} />);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
});

test("a failed load says so instead of showing no events", async () => {
  backend({ events: new Response(null, { status: 500 }) });
  render(<SocietyEvents societyId={SOCIETY} />);

  expect(
    await screen.findByText("Unable to load your society's events"),
  ).toBeDefined();
});
