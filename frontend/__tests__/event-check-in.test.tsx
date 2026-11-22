import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import { EventCheckIn } from "../src/components/events/EventCheckIn";

const fetchMock = vi.fn<typeof fetch>();
const now = new Date("2026-11-04T01:00:00Z");
const requestId = "a85bd568-215d-45be-8501-c21bb6bf3941";
const nextRequestId = "a85bd568-215d-45be-8501-c21bb6bf3942";
const membershipId = "d6cc85cf-f009-4aba-b801-ec05f34ef612";
const base = "/api/societies/chess/events";
const event = {
  eventId: "welcome",
  title: "Chess Welcome Night",
  location: "Roundhouse",
  startsAt: "2026-11-04T00:00:00Z",
  endsAt: "2026-11-04T03:00:00Z",
  status: "PUBLISHED",
  running: true,
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function request(simulated = false, id = requestId, duration = 60_000) {
  return {
    requestId: id,
    simulated,
    walletUri: simulated
      ? `urn:unswsoc:simulated-check-in:${id}`
      : `openid4vp://authorize?request_uri=https%3A%2F%2Fwallet.example%2F${id}`,
    requestedClaims: ["membership_id", "society_id", "member"],
    expiresAt: new Date(now.getTime() + duration).toISOString(),
  };
}

function result(
  status: string,
  options: {
    simulated?: boolean;
    id?: string;
    reasonCode?: string;
    checkedInAt?: string;
  } = {},
) {
  const accepted = ["ADMITTED", "ALREADY_CHECKED_IN"].includes(status);
  return {
    requestId: options.id ?? requestId,
    status,
    reasonCode: options.reasonCode ?? null,
    simulated: options.simulated ?? false,
    checkedInAt: accepted ? (options.checkedInAt ?? now.toISOString()) : null,
    attendeeName: accepted ? "Alice" : null,
  };
}

type Handler = (
  path: string,
  init?: RequestInit,
) => Response | Promise<Response> | undefined;

function backend(handler: Handler = () => undefined, events = [event]) {
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input);
    const response = await handler(path, init);
    if (response) return response;
    if (path === `${base}/check-in`) return json(events);
    if (path === "/api/auth/csrf") return json({});
    if (path.endsWith("/attendance")) return json([]);
    if (path.endsWith("/members"))
      return json([{ membershipId, displayName: "Alice" }]);
    if (path.endsWith("/check-ins")) return json(request());
    if (path.endsWith("/result")) return json(result("PENDING"));
    throw new Error(`Unexpected request: ${path}`);
  });
}

async function show() {
  await act(async () => {
    render(<EventCheckIn societyId="chess" />);
  });
}

async function open() {
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Open check-in" }));
  });
}

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(now);
  vi.stubGlobal("fetch", fetchMock);
  document.cookie = "XSRF-TOKEN=check-in-csrf; path=/";
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
  vi.useRealTimers();
});

test("a running event opens a minimal wallet QR, admits and rotates for the next attendee", async () => {
  let starts = 0;
  let admitted = false;
  backend((path) => {
    if (path.endsWith("/check-ins"))
      return json(request(false, ++starts === 1 ? requestId : nextRequestId));
    if (path.endsWith(`/${requestId}/result`)) {
      admitted = true;
      return json(result("ADMITTED"));
    }
    if (path.endsWith(`/${nextRequestId}/result`))
      return json(result("PENDING", { id: nextRequestId }));
    if (path.endsWith("/attendance"))
      return json(
        admitted
          ? [
              {
                attendanceId: "attendance-1",
                displayName: "Alice",
                checkedInAt: now.toISOString(),
              },
            ]
          : [],
      );
  });
  await show();
  expect(screen.getByText("Running — check-in open")).toBeDefined();
  await open();
  expect(screen.getByText("Admitted")).toBeDefined();
  expect(screen.getByText("Attendance (1)")).toBeDefined();
  const start = fetchMock.mock.calls.find(([path]) =>
    String(path).endsWith("/check-ins"),
  );
  expect(start?.[1]?.method).toBe("POST");
  expect(new Headers(start?.[1]?.headers).get("X-XSRF-TOKEN")).toBe(
    "check-in-csrf",
  );
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Next attendee" }));
  });
  expect(screen.queryByText("Admitted")).toBeNull();
  expect(
    screen
      .getByRole("link", { name: "Open credential wallet" })
      .getAttribute("href"),
  ).toBe(request(false, nextRequestId).walletUri);
  expect(screen.getByTitle("Event check-in QR code")).toBeDefined();
  expect(starts).toBe(2);
});

test("scheduled, draft, cancelled, completed and ended events show why check-in is closed", async () => {
  const events = [
    {
      ...event,
      eventId: "future",
      title: "Next week",
      startsAt: "2026-11-11T01:00:00Z",
      endsAt: "2026-11-11T02:00:00Z",
      running: false,
    },
    {
      ...event,
      eventId: "draft",
      title: "Draft event",
      status: "DRAFT",
      running: false,
    },
    {
      ...event,
      eventId: "cancelled",
      title: "Cancelled event",
      status: "CANCELLED",
      running: false,
    },
    {
      ...event,
      eventId: "past",
      title: "Past event",
      endsAt: "2026-11-04T00:30:00Z",
      running: false,
    },
    {
      ...event,
      eventId: "completed",
      title: "Completed event",
      status: "COMPLETED",
      running: false,
    },
  ];
  backend(() => undefined, events);
  await show();
  expect(
    screen.getByText(
      "Not running — check-in closed outside the event schedule",
    ),
  ).toBeDefined();
  expect(
    screen.getByRole<HTMLButtonElement>("button", { name: "Open check-in" })
      .disabled,
  ).toBe(true);
  for (const [id, label] of [
    ["draft", "Draft — check-in closed"],
    ["cancelled", "Cancelled — check-in closed"],
    ["completed", "Completed — check-in closed"],
    ["past", "Not running — check-in closed outside the event schedule"],
  ]) {
    await act(async () => {
      fireEvent.change(screen.getByLabelText("Event"), {
        target: { value: id },
      });
    });
    expect(screen.getByText(label)).toBeDefined();
  }
  expect(
    fetchMock.mock.calls.some(([path]) => String(path).endsWith("/check-ins")),
  ).toBe(false);
});

test.each([
  [
    "EXPIRED",
    "FRESHNESS_CHECK_FAILED",
    "Entry refused: credential validity or freshness check failed",
  ],
  [
    "REVOKED",
    "STATUS_CHECK_FAILED",
    "Entry refused: credential status check failed",
  ],
  [
    "INVALID",
    "RESULT_INVALID",
    "Entry refused: membership proof could not be verified",
  ],
  [
    "WRONG_SOCIETY",
    "SOCIETY_MISMATCH",
    "Entry refused: membership is for another society",
  ],
])(
  "simulated %s refuses entry, labels the test QR honestly and never records attendance",
  async (outcome, reasonCode, message) => {
    backend((path, init) => {
      if (path.endsWith("/check-ins")) return json(request(true));
      if (path.endsWith("/result"))
        return json(result("PENDING", { simulated: true }));
      if (path.endsWith("/simulate")) {
        expect(JSON.parse(String(init?.body))).toEqual({
          membershipId,
          outcome,
        });
        return json(result("REFUSED", { simulated: true, reasonCode }));
      }
    });
    await show();
    await open();
    expect(
      screen.getByText("TEST MODE: simulated event check-in"),
    ).toBeDefined();
    expect(screen.getByTitle("Simulated event check-in QR code")).toBeDefined();
    expect(
      screen.queryByRole("link", { name: "Open credential wallet" }),
    ).toBeNull();
    fireEvent.change(screen.getByLabelText("Test member"), {
      target: { value: membershipId },
    });
    fireEvent.change(screen.getByLabelText("Test outcome"), {
      target: { value: outcome },
    });
    await act(async () => {
      fireEvent.click(
        screen.getByRole("button", { name: "Submit simulated proof" }),
      );
    });
    expect(screen.getByText(message)).toBeDefined();
    expect(screen.queryByText("Admitted")).toBeNull();
    expect(screen.getByText("Attendance (0)")).toBeDefined();
    expect(
      fetchMock.mock.calls.filter(([path]) =>
        String(path).endsWith("/attendance"),
      ),
    ).toHaveLength(1);
  },
);

test("a duplicate displays the original check-in time and retains a single attendance entry", async () => {
  const original = "2026-11-04T00:15:00Z";
  backend((path) => {
    if (path.endsWith("/result"))
      return json(result("ALREADY_CHECKED_IN", { checkedInAt: original }));
    if (path.endsWith("/attendance"))
      return json([
        {
          attendanceId: "original",
          displayName: "Alice",
          checkedInAt: original,
        },
      ]);
  });
  await show();
  await open();
  expect(screen.getByText("Already checked in")).toBeDefined();
  expect(
    screen.getByText(/Original check-in: 4 Nov 2026, 11:15:00 am/),
  ).toBeDefined();
  expect(
    screen.getByText("No additional attendance entry was created."),
  ).toBeDefined();
  expect(screen.getByText("Attendance (1)")).toBeDefined();
  expect(screen.getAllByRole("row")).toHaveLength(2);
});

test("a provider outage is retryable on the same request without implying admission", async () => {
  let polls = 0;
  backend((path) => {
    if (path.endsWith("/result"))
      return json(
        ++polls === 1
          ? result("UNAVAILABLE", { reasonCode: "PROVIDER_UNAVAILABLE" })
          : result("ADMITTED"),
      );
  });
  await show();
  await open();
  expect(
    screen.getByText("Check-in not confirmed: verifier unavailable"),
  ).toBeDefined();
  expect(screen.queryByText("Admitted")).toBeNull();
  expect(
    screen.getByRole<HTMLButtonElement>("button", { name: "Next attendee" })
      .disabled,
  ).toBe(true);
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Check status again" }));
  });
  expect(screen.getByText("Admitted")).toBeDefined();
  expect(
    fetchMock.mock.calls.filter(([path]) =>
      String(path).endsWith("/check-ins"),
    ),
  ).toHaveLength(1);
});

test.each([401, 403])("HTTP %s prevents opening a check-in", async (status) => {
  backend((path) =>
    path === `${base}/check-in` ? json({}, status) : undefined,
  );
  await show();
  expect(
    screen.getByText(
      status === 401
        ? "Sign in again to check in attendees."
        : "Only current executives of this society can manage event check-in.",
    ),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Open check-in" })).toBeNull();
});

test("switching event cancels polling and ignores a late admission for the previous event", async () => {
  let finish!: (response: Response) => void;
  let oldSignal: AbortSignal | null | undefined;
  backend(
    (path, init) => {
      if (path.endsWith(`/${requestId}/result`)) {
        oldSignal = init?.signal;
        return new Promise<Response>((resolve) => {
          finish = resolve;
        });
      }
    },
    [event, { ...event, eventId: "social", title: "Chess Social" }],
  );
  await show();
  await open();
  expect(
    screen.getByRole("link", { name: "Open credential wallet" }),
  ).toBeDefined();
  await act(async () => {
    fireEvent.change(screen.getByLabelText("Event"), {
      target: { value: "social" },
    });
  });
  expect(oldSignal?.aborted).toBe(true);
  await act(async () => {
    finish(json(result("ADMITTED")));
  });
  expect(screen.queryByText("Admitted")).toBeNull();
  expect(
    screen.queryByRole("link", { name: "Open credential wallet" }),
  ).toBeNull();
  expect(screen.getByRole("heading", { name: "Chess Social" })).toBeDefined();
  expect(screen.getByRole("button", { name: "Open check-in" })).toBeDefined();
});

test("polls never overlap and stops automatically after the bounded retry period", async () => {
  let polls = 0;
  let finish!: (response: Response) => void;
  backend((path) => {
    if (path.endsWith("/check-ins"))
      return json(request(false, requestId, 3_000));
    if (path.endsWith("/result")) {
      polls++;
      return polls === 1
        ? new Promise<Response>((resolve) => {
            finish = resolve;
          })
        : json(result("PENDING"));
    }
  });
  await show();
  await open();
  await act(() => vi.advanceTimersByTimeAsync(4_000));
  expect(polls).toBe(1);
  await act(async () => {
    finish(json(result("PENDING")));
  });
  await act(() => vi.advanceTimersByTimeAsync(180_000));
  expect(screen.getByText("Automatic status checks have paused")).toBeDefined();
  const stoppedAt = polls;
  await act(() => vi.advanceTimersByTimeAsync(20_000));
  expect(polls).toBe(stoppedAt);
  expect(screen.queryByText("Admitted")).toBeNull();
});

test("a device clock ahead of the server still displays its fresh wallet QR", async () => {
  vi.setSystemTime(new Date(now.getTime() + 86_400_000));
  backend();
  await show();
  await open();
  expect(
    screen
      .getByRole("link", { name: "Open credential wallet" })
      .getAttribute("href"),
  ).toBe(request().walletUri);
  expect(screen.getByTitle("Event check-in QR code")).toBeDefined();
  expect(screen.getByText("Waiting for the attendee's wallet")).toBeDefined();
});

test("a simulated outage answer is sent once and status retries do not offer to answer again", async () => {
  let answered = false;
  backend((path) => {
    if (path.endsWith("/check-ins")) return json(request(true));
    if (path.endsWith("/simulate")) {
      answered = true;
      return json(
        result("UNAVAILABLE", {
          simulated: true,
          reasonCode: "PROVIDER_UNAVAILABLE",
        }),
      );
    }
    if (path.endsWith("/result"))
      return json(
        result(answered ? "UNAVAILABLE" : "PENDING", { simulated: true }),
      );
  });
  await show();
  await open();
  fireEvent.change(screen.getByLabelText("Test member"), {
    target: { value: membershipId },
  });
  fireEvent.change(screen.getByLabelText("Test outcome"), {
    target: { value: "SERVICE_UNAVAILABLE" },
  });
  await act(async () => {
    fireEvent.click(
      screen.getByRole("button", { name: "Submit simulated proof" }),
    );
  });
  await act(async () => {
    fireEvent.click(screen.getByRole("button", { name: "Check status again" }));
  });
  expect(
    screen.getByText("Check-in not confirmed: verifier unavailable"),
  ).toBeDefined();
  expect(
    screen.queryByRole("button", { name: "Submit simulated proof" }),
  ).toBeNull();
  expect(
    fetchMock.mock.calls.filter(([path]) => String(path).endsWith("/simulate")),
  ).toHaveLength(1);
});
