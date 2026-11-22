import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { Activity } from "react";
import { CreateEvent } from "../src/components/events/CreateEvent";
import { instantToLocalInput } from "../src/lib/dates";

const SOCIETY = "robotics-id";
const MINE = [
  { societyId: SOCIETY, name: "UNSW Robotics Society", pendingApplications: 0 },
];
const DAY = 24 * 60 * 60 * 1000;
// A datetime-local value some days from now, in the browser's time zone
const inDays = (days: number) =>
  instantToLocalInput(new Date(Date.now() + days * DAY).toISOString());

const fetchMock = vi.fn<typeof fetch>();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

function backend({
  mine = MINE as unknown[],
  created,
}: {
  mine?: unknown[];
  created?: (body: Record<string, unknown>) => Response;
}) {
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    if (url === "/api/executive/societies") return json(mine);
    if (init?.method === "POST" && url === `/api/societies/${SOCIETY}/events`)
      return created
        ? created(JSON.parse(String(init.body)) as Record<string, unknown>)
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

const fill = (label: string, value: string) =>
  fireEvent.change(screen.getByLabelText(label), { target: { value } });

const submit = () =>
  fireEvent.click(
    within(screen.getByRole("form", { name: "Create event" })).getByRole(
      "button",
      { name: "Create event" },
    ),
  );

function fillValidEvent() {
  fill("Event title", "  Robotics Build Night ");
  fill("Date and time", inDays(3));
  fill("Ends", inDays(3.1));
  fill("Location", "Ainsworth J17, Room 203");
  fill("Capacity", "40");
}

const posts = () =>
  fetchMock.mock.calls.filter(([, init]) => init?.method === "POST");

test("shows the form with the society to go back to, members only by default", async () => {
  backend({});
  render(<CreateEvent societyId={SOCIETY} />);

  expect(
    await screen.findByRole("heading", { name: "Create event" }),
  ).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: /UNSW Robotics Society/ })
      .getAttribute("href"),
  ).toBe(`/my-society/${SOCIETY}/events`);
  expect(
    (screen.getByLabelText("Eligibility") as HTMLSelectElement).value,
  ).toBe("MEMBERS_ONLY");
});

test("explains what is missing and sends nothing", async () => {
  backend({});
  render(<CreateEvent societyId={SOCIETY} />);
  await screen.findByRole("heading", { name: "Create event" });

  submit();

  expect(screen.getByText("Enter the event title.")).toBeDefined();
  expect(screen.getByText("Choose when the event starts.")).toBeDefined();
  expect(screen.getByText("Choose when the event ends.")).toBeDefined();
  expect(screen.getByText("Enter where the event is held.")).toBeDefined();
  expect(screen.getByText("Enter a capacity from 1 to 10,000.")).toBeDefined();
  expect(posts()).toHaveLength(0);
});

test("refuses a start in the past, an end before the start and a capacity of 0", async () => {
  backend({});
  render(<CreateEvent societyId={SOCIETY} />);
  await screen.findByRole("heading", { name: "Create event" });
  fillValidEvent();
  fill("Date and time", inDays(-1));
  fill("Ends", inDays(-2));
  fill("Capacity", "0");

  submit();

  expect(screen.getByText("The event must start in the future.")).toBeDefined();
  expect(screen.getByText("The event must end after it starts.")).toBeDefined();
  expect(screen.getByText("Enter a capacity from 1 to 10,000.")).toBeDefined();
  expect(posts()).toHaveLength(0);
});

test("creates the event and says it is on the society page", async () => {
  let sent: Record<string, unknown> | undefined;
  backend({
    created: (body) => {
      sent = body;
      return json(
        {
          ...body,
          eventId: "e-1",
          societyId: SOCIETY,
          status: "PUBLISHED",
          registeredCount: 0,
          changedAt: null,
        },
        201,
      );
    },
  });
  render(<CreateEvent societyId={SOCIETY} />);
  await screen.findByRole("heading", { name: "Create event" });
  fillValidEvent();
  fill("Eligibility", "ALL_STUDENTS");

  submit();

  expect(await screen.findByText("Event created")).toBeDefined();
  expect(
    screen.getByText(
      "Robotics Build Night now appears on the UNSW Robotics Society page.",
    ),
  ).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: "View society page" })
      .getAttribute("href"),
  ).toBe(`/societies/${SOCIETY}`);
  expect(sent).toMatchObject({
    title: "Robotics Build Night",
    location: "Ainsworth J17, Room 203",
    capacity: 40,
    eligibility: "ALL_STUDENTS",
  });
  expect(Date.parse(String(sent?.endsAt))).toBeGreaterThan(
    Date.parse(String(sent?.startsAt)),
  );
});

test("someone who doesn't run the society sees access denied, not the form", async () => {
  backend({ mine: [] });
  render(<CreateEvent societyId={SOCIETY} />);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
  expect(screen.queryByRole("form")).toBeNull();
});

test("if the backend refuses, the executive is told and the form keeps what they typed", async () => {
  backend({
    created: () => json({ status: 403, code: "NOT_SOCIETY_EXECUTIVE" }, 403),
  });
  render(<CreateEvent societyId={SOCIETY} />);
  await screen.findByRole("heading", { name: "Create event" });
  fillValidEvent();

  submit();

  expect(
    await screen.findByText(
      "You are not an executive of this society. Nothing was changed.",
    ),
  ).toBeDefined();
  expect((screen.getByLabelText("Event title") as HTMLInputElement).value).toBe(
    "  Robotics Build Night ",
  );
});

test("coming back to the page after creating doesn't show the created dialog again", async () => {
  backend({
    created: (body) =>
      json(
        {
          ...body,
          eventId: "e-1",
          societyId: SOCIETY,
          status: "PUBLISHED",
          registeredCount: 0,
          changedAt: null,
        },
        201,
      ),
  });
  const page = (mode: "visible" | "hidden") => (
    <Activity mode={mode}>
      <CreateEvent societyId={SOCIETY} />
    </Activity>
  );
  const { rerender } = render(page("visible"));
  await screen.findByRole("heading", { name: "Create event" });
  fillValidEvent();
  submit();
  await screen.findByText("Event created");

  rerender(page("hidden"));
  rerender(page("visible"));

  expect(
    await screen.findByRole("heading", { name: "Create event" }),
  ).toBeDefined();
  expect(screen.queryByText("Event created")).toBeNull();
});

test("a suspended society's executive is told events are paused", async () => {
  backend({
    created: () =>
      json({ status: 409, code: "SOCIETY_SUSPENDED", message: "x" }, 409),
  });
  render(<CreateEvent societyId={SOCIETY} />);
  await screen.findByRole("heading", { name: "Create event" });
  fillValidEvent();

  submit();

  expect(
    await screen.findByText(
      "This society is suspended, so its events are paused until an admin reactivates it.",
    ),
  ).toBeDefined();
});
