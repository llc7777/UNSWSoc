import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { Activity } from "react";
import { EditEvent } from "../src/components/events/EditEvent";

const SOCIETY = "robotics-id";
const EVENTS = `/api/societies/${SOCIETY}/events`;
const MINE = [
  { societyId: SOCIETY, name: "UNSW Robotics Society", pendingApplications: 0 },
];
const DAY = 24 * 60 * 60 * 1000;
const iso = (days: number) => new Date(Date.now() + days * DAY).toISOString();

function event(overrides: Record<string, unknown> = {}) {
  return {
    eventId: "e-1",
    societyId: SOCIETY,
    title: "Robotics Build Night",
    location: "Ainsworth J17, Room 203",
    startsAt: iso(3),
    endsAt: iso(3.1),
    capacity: 40,
    eligibility: "MEMBERS_ONLY",
    status: "PUBLISHED",
    registeredCount: 12,
    changedAt: null,
    ...overrides,
  };
}

const fetchMock = vi.fn<typeof fetch>();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function backend({
  events = [event()] as unknown[],
  mine = MINE as unknown[],
  updated,
}: {
  events?: unknown[];
  mine?: unknown[];
  updated?: (body: Record<string, unknown>) => Response;
}) {
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    if (url === "/api/executive/societies") return json(mine);
    if (url === EVENTS) return json(events);
    if (init?.method === "PUT" && url === `${EVENTS}/e-1`)
      return updated
        ? updated(JSON.parse(String(init.body)) as Record<string, unknown>)
        : new Response(null, { status: 500 });
    return new Response(null, { status: 404 });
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

const field = (label: string) =>
  screen.getByLabelText(label) as HTMLInputElement;

const fill = (label: string, value: string) =>
  fireEvent.change(field(label), { target: { value } });

const save = () =>
  fireEvent.click(
    within(screen.getByRole("form", { name: "Edit event" })).getByRole(
      "button",
      { name: "Save changes" },
    ),
  );

test("the form starts with the event's current details", async () => {
  backend({});
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);

  expect(
    await screen.findByRole("heading", { name: "Edit event" }),
  ).toBeDefined();
  expect(field("Event title").value).toBe("Robotics Build Night");
  expect(field("Location").value).toBe("Ainsworth J17, Room 203");
  expect(field("Capacity").value).toBe("40");
  expect(field("Date and time").value).not.toBe("");
  expect(screen.getByText("12 students are already registered.")).toBeDefined();
});

test("saves the changes and confirms them", async () => {
  let sent: Record<string, unknown> | undefined;
  backend({
    updated: (body) => {
      sent = body;
      return json(event({ ...body, changedAt: new Date().toISOString() }));
    },
  });
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);
  await screen.findByRole("heading", { name: "Edit event" });
  fill("Location", "Library L5");
  fill("Capacity", "60");

  save();

  expect(await screen.findByText("Changes saved")).toBeDefined();
  expect(sent).toMatchObject({
    title: "Robotics Build Night",
    location: "Library L5",
    capacity: 60,
    eligibility: "MEMBERS_ONLY",
  });
  expect(
    screen.getByRole("link", { name: "Back to events" }).getAttribute("href"),
  ).toBe(`/my-society/${SOCIETY}/events`);

  // Closing the confirmation keeps what was saved, so a second save can't undo the first
  fireEvent.keyDown(screen.getByRole("dialog"), { key: "Escape" });
  await waitFor(() => expect(screen.queryByText("Changes saved")).toBeNull());
  expect(field("Location").value).toBe("Library L5");
  expect(field("Capacity").value).toBe("60");
});

test("capacity can't go below the students already registered", async () => {
  backend({});
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);
  await screen.findByRole("heading", { name: "Edit event" });
  fill("Capacity", "5");

  save();

  expect(
    screen.getByText(
      "12 students are already registered, so the capacity can't be lower.",
    ),
  ).toBeDefined();
  expect(fetchMock.mock.calls.some(([, init]) => init?.method === "PUT")).toBe(
    false,
  );
});

test("an event that started meanwhile is refused by the backend and the executive is told", async () => {
  backend({ updated: () => json({ status: 409 }, 409) });
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);
  await screen.findByRole("heading", { name: "Edit event" });

  save();

  expect(
    await screen.findByText(
      "This event has started or was cancelled, so it can't be changed any more.",
    ),
  ).toBeDefined();
});

test.each([
  [
    "a cancelled event",
    event({ status: "CANCELLED" }),
    "This event can't be changed",
  ],
  [
    "an event that has started",
    event({ startsAt: iso(-0.01) }),
    "This event can't be changed",
  ],
  ["another society's event", event({ eventId: "other" }), "Event not found"],
])("%s gets no form", async (_name, shown, title) => {
  backend({ events: [shown] });
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);

  expect(await screen.findByText(title)).toBeDefined();
  expect(screen.queryByRole("form")).toBeNull();
});

test("someone who doesn't run the society sees access denied", async () => {
  backend({ mine: [] });
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
});

test("coming back to the page after saving doesn't show the saved dialog again", async () => {
  // Like the real backend, the list returns the saved version from then on
  const stored = [event()];
  backend({
    events: stored,
    updated: (body) => {
      stored[0] = event({ ...body, changedAt: new Date().toISOString() });
      return json(stored[0]);
    },
  });
  // Next keeps a visited page alive and hidden, like this, and shows it again on return
  const page = (mode: "visible" | "hidden") => (
    <Activity mode={mode}>
      <EditEvent societyId={SOCIETY} eventId="e-1" />
    </Activity>
  );
  const { rerender } = render(page("visible"));
  await screen.findByRole("heading", { name: "Edit event" });
  fill("Location", "Library L5");
  save();
  await screen.findByText("Changes saved");

  rerender(page("hidden"));
  rerender(page("visible"));

  expect(
    await screen.findByRole("heading", { name: "Edit event" }),
  ).toBeDefined();
  expect(screen.queryByText("Changes saved")).toBeNull();
  expect(field("Location").value).toBe("Library L5");
});

test("making an event members only warns first, and explains if non-members are registered", async () => {
  backend({
    events: [event({ eligibility: "ALL_STUDENTS" })],
    updated: () =>
      json({ status: 409, code: "EVENT_HAS_NON_MEMBERS", message: "x" }, 409),
  });
  render(<EditEvent societyId={SOCIETY} eventId="e-1" />);
  await screen.findByRole("heading", { name: "Edit event" });

  fill("Eligibility", "MEMBERS_ONLY");
  expect(
    screen.getByText(
      "This can't be saved if any registered student isn't an active member.",
    ),
  ).toBeDefined();
  save();

  expect(
    await screen.findByText(
      "Some registered students aren't active members, so this event can't be made members only. Keep it open to all students.",
    ),
  ).toBeDefined();
});
