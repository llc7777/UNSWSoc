import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { EventDetail } from "../src/components/events/EventDetail";

const push = vi.fn();
// One object, like Next's router, so effects that depend on it are not restarted every render
const router = { push, replace: vi.fn() };
vi.mock("next/navigation", () => ({
  useRouter: () => router,
  usePathname: () => "/societies/robotics-id/events/e-1",
}));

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
  cancelled,
}: {
  shown?: unknown;
  memberships?: unknown[];
  mine?: unknown[] | Response;
  registered?: Response;
  cancelled?: Response;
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
      case `POST /api/societies/${SOCIETY}/events/e-1/registration/cancel`:
        return cancelled ?? new Response(null, { status: 500 });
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
  push.mockReset();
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

test("an active member registers and is taken to the dashboard to see it confirmed", async () => {
  backend({ registered: json(event({ registeredCount: 33 }), 201) });
  renderEvent();

  expect(
    await screen.findByText("You are an Active member, so you can register."),
  ).toBeDefined();
  fireEvent.click(screen.getByRole("button", { name: "Register" }));

  await waitFor(() =>
    expect(push).toHaveBeenCalledWith("/dashboard?registered=e-1"),
  );
  expect(screen.getByText("You're registered for this event.")).toBeDefined();
  expect(screen.getByText("7 of 40 left")).toBeDefined();
  expect(screen.queryByRole("button", { name: "Register" })).toBeNull();
});

test("a student who isn't a member is refused, with Register greyed out", async () => {
  backend({ memberships: [] });
  renderEvent();

  expect(
    await screen.findByText("Registration refused: members only"),
  ).toBeDefined();
  expect(
    screen.getByText(
      "Only Active members of UNSW Robotics Society can register. Apply to join first.",
    ),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Register" })).toHaveProperty(
    "disabled",
    true,
  );
});

test("a full event says registration is closed, with a Full badge", async () => {
  backend({ shown: event({ registeredCount: 40 }) });
  renderEvent();

  expect(await screen.findByText("Registration closed")).toBeDefined();
  expect(
    screen.getByText("This event is full; all 40 places are taken."),
  ).toBeDefined();
  expect(screen.getByText("Full")).toBeDefined();
  expect(screen.getByText("0 of 40 left")).toBeDefined();
  expect(screen.getByRole("button", { name: "Register" })).toHaveProperty(
    "disabled",
    true,
  );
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
    "cancelled",
    { shown: event({ status: "CANCELLED" }) },
    "UNSW Robotics Society cancelled this event.",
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
])(
  "%s: registration is closed and Register is greyed out",
  async (_name, setup, message) => {
    backend(setup as Parameters<typeof backend>[0]);
    renderEvent();

    expect(await screen.findByText(message)).toBeDefined();
    expect(screen.getByText("Registration closed")).toBeDefined();
    expect(screen.getByRole("button", { name: "Register" })).toHaveProperty(
      "disabled",
      true,
    );
  },
);

test.each([
  [
    "already registered",
    { mine: [{ eventId: "e-1" }] },
    "You're registered for this event.",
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

test.each([
  [
    "EVENT_FULL",
    409,
    "The last place was taken before your registration went through.",
  ],
  ["ALREADY_REGISTERED", 409, "You're already registered for this event."],
  [
    "EVENT_CLOSED",
    409,
    "Registration closed: the event has started or was cancelled.",
  ],
  [
    "NOT_ACTIVE_MEMBER",
    403,
    "Only Active members of UNSW Robotics Society can register. Apply to join first.",
  ],
])(
  "a %s refusal from the backend is explained",
  async (code, status, message) => {
    backend({ registered: json({ status, code, message: "x" }, status) });
    renderEvent();

    fireEvent.click(await screen.findByRole("button", { name: "Register" }));

    expect(await screen.findByText(message)).toBeDefined();
  },
);

test("an event that isn't listed says so", async () => {
  backend({ shown: event({ eventId: "other" }) });
  renderEvent();

  expect(
    await screen.findByText(
      "This event doesn't exist or isn't listed any more.",
    ),
  ).toBeDefined();
});

test("a registered student cancels, and the place is released", async () => {
  backend({
    mine: [{ eventId: "e-1" }],
    cancelled: json(event({ registeredCount: 31 })),
  });
  renderEvent();

  fireEvent.click(
    await screen.findByRole("button", { name: "Cancel registration" }),
  );
  expect(
    screen.getByText(
      "Cancelling releases your place, so someone else can take it.",
    ),
  ).toBeDefined();
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", {
      name: "Cancel registration",
    }),
  );

  expect(
    await screen.findByText(
      "Registration cancelled. Your place has been released.",
    ),
  ).toBeDefined();
  expect(screen.getByText("9 of 40 left")).toBeDefined();
  expect(screen.getByRole("button", { name: "Register" })).toHaveProperty(
    "disabled",
    false,
  );
});

test("once the event has started, a registration can't be cancelled here", async () => {
  backend({
    mine: [{ eventId: "e-1" }],
    shown: event({
      startsAt: new Date(Date.now() - 0.01 * DAY).toISOString(),
      endsAt: new Date(Date.now() + 0.1 * DAY).toISOString(),
    }),
  });
  renderEvent();

  expect(
    await screen.findByText("You're registered for this event."),
  ).toBeDefined();
  expect(
    screen.queryByRole("button", { name: "Cancel registration" }),
  ).toBeNull();
});
