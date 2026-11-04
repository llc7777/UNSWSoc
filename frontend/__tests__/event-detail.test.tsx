import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { EventDetail } from "../src/components/events/EventDetail";

const SOCIETY = "robotics-id";
const ROBOTICS = {
  id: SOCIETY,
  slug: "robotics",
  name: "UNSW Robotics Society",
  description: "",
  category: null,
  executives: [],
  links: [],
};
const DAY = 24 * 60 * 60 * 1000;

function event(overrides: Record<string, unknown> = {}) {
  return {
    eventId: "e-1",
    societyId: SOCIETY,
    title: "Robotics Build Night",
    location: "Ainsworth J17, Room 203",
    // Fri 15 Oct 2027, 6:00 pm to 9:00 pm in Sydney, unless a test moves it
    startsAt: "2027-10-15T07:00:00Z",
    endsAt: "2027-10-15T10:00:00Z",
    capacity: 40,
    eligibility: "MEMBERS_ONLY",
    status: "PUBLISHED",
    registeredCount: 32,
    changedAt: null,
    ...overrides,
  };
}

const ACTIVE = {
  societyId: SOCIETY,
  societyName: "UNSW Robotics Society",
  status: "ACTIVE",
  joinedAt: "2026-01-10T03:00:00Z",
  expiresAt: null,
};

const fetchMock = vi.fn<typeof fetch>();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function backend({
  shown = event() as unknown,
  memberships = [ACTIVE] as unknown[],
  mine = [] as unknown[] | Response,
  registered,
}: {
  shown?: unknown;
  memberships?: unknown[];
  mine?: unknown[] | Response;
  registered?: Response;
}) {
  fetchMock.mockImplementation(async (input, init) => {
    const key = `${init?.method ?? "GET"} ${String(input)}`;
    switch (key) {
      case `GET /api/societies/${SOCIETY}`:
        return json(ROBOTICS);
      case `GET /api/societies/${SOCIETY}/events`:
        return json([shown]);
      case "GET /api/me/memberships":
        return json(memberships);
      case "GET /api/me/events":
        return mine instanceof Response ? mine : json(mine);
      case `POST /api/societies/${SOCIETY}/events/e-1/registrations`:
        return registered ?? new Response(null, { status: 500 });
      default:
        return new Response(null, { status: 404 });
    }
  });
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  document.cookie = "XSRF-TOKEN=token-123";
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

const renderEvent = () =>
  render(<EventDetail societyId={SOCIETY} eventId="e-1" />);

test("shows when and where, who can come, places left and the host", async () => {
  backend({});
  renderEvent();

  expect(
    await screen.findByRole("heading", { name: "Robotics Build Night" }),
  ).toBeDefined();
  expect(
    screen.getByText(
      "Fri 15 Oct 2027 · 6:00 pm to 9:00 pm · Ainsworth J17, Room 203",
    ),
  ).toBeDefined();
  expect(screen.getByText("Members only")).toBeDefined();
  expect(screen.getByText("Active members only")).toBeDefined();
  expect(screen.getByText("8 of 40 left")).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: /UNSW Robotics Society/ })
      .getAttribute("href"),
  ).toBe(`/societies/${SOCIETY}`);
});

test("an active member registers and is told it's on their dashboard", async () => {
  backend({ registered: json(event({ registeredCount: 33 }), 201) });
  renderEvent();

  expect(
    await screen.findByText("You are an Active member, so you can register."),
  ).toBeDefined();
  fireEvent.click(screen.getByRole("button", { name: "Register" }));

  expect(
    await screen.findByText(
      "You're registered. This event is now on your dashboard.",
    ),
  ).toBeDefined();
  expect(screen.getByText("7 of 40 left")).toBeDefined();
  expect(screen.queryByRole("button", { name: "Register" })).toBeNull();
});

test("a student who isn't a member can't register for a members only event", async () => {
  backend({ memberships: [] });
  renderEvent();

  expect(
    await screen.findByText(
      "Only active members of UNSW Robotics Society can register. Join the society to take part.",
    ),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Register" })).toBeNull();
});

test("an event for all students can be registered for without a membership", async () => {
  backend({ memberships: [], shown: event({ eligibility: "ALL_STUDENTS" }) });
  renderEvent();

  expect(
    await screen.findByText(
      "Open to all current UNSW students, so you can register.",
    ),
  ).toBeDefined();
  expect(screen.getByText("All current students")).toBeDefined();
  expect(screen.getByRole("button", { name: "Register" })).toBeDefined();
});

test.each([
  [
    "already registered",
    { mine: [{ eventId: "e-1" }] },
    "You're registered for this event.",
  ],
  ["full", { shown: event({ registeredCount: 40 }) }, "This event is full."],
  [
    "cancelled",
    { shown: event({ status: "CANCELLED" }) },
    "This event was cancelled by UNSW Robotics Society.",
  ],
  [
    "started",
    {
      shown: event({
        startsAt: new Date(Date.now() - 0.01 * DAY).toISOString(),
        endsAt: new Date(Date.now() + 0.1 * DAY).toISOString(),
      }),
    },
    "Registration closed when the event started.",
  ],
  [
    "unknown registration",
    { mine: new Response(null, { status: 500 }) },
    "We couldn't check whether you can register, so registering is paused.",
  ],
])("%s: no Register button", async (_name, setup, message) => {
  backend(setup as Parameters<typeof backend>[0]);
  renderEvent();

  expect(await screen.findByText(message)).toBeDefined();
  expect(screen.queryByRole("button", { name: "Register" })).toBeNull();
});

test("if the backend refuses, the student is told why", async () => {
  backend({ registered: json({ status: 409 }, 409) });
  renderEvent();

  fireEvent.click(await screen.findByRole("button", { name: "Register" }));

  expect(
    await screen.findByText(
      "You couldn't be registered: you may already be registered, or the event is full or has closed.",
    ),
  ).toBeDefined();
});

test("an event that isn't listed says so", async () => {
  backend({ shown: event({ eventId: "other" }) });
  renderEvent();

  expect(
    await screen.findByText(
      "This event doesn't exist or isn't listed any more.",
    ),
  ).toBeDefined();
});
