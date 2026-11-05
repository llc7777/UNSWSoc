import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { SocietyDetail } from "../src/components/societies/SocietyDetail";

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

const CHESS = {
  id: "chess-id",
  slug: "chess",
  name: "Chess Society",
  description: "Weekly games and tournaments.",
  category: "SPECIAL_INTEREST",
  executives: [{ title: "President", displayName: "Emma" }],
  links: [],
};

function application(status: "PENDING" | "APPROVED" | "REJECTED") {
  return {
    id: "app-1",
    societyId: "chess-id",
    societyName: "Chess Society",
    status,
    appliedAt: "2026-10-02T03:00:00Z",
  };
}

function membership(status: "ACTIVE" | "EXPIRED" | "REVOKED") {
  return {
    societyId: "chess-id",
    societyName: "Chess Society",
    status,
    joinedAt: "2026-01-10T03:00:00Z",
    expiresAt: "2026-12-31T12:59:59Z",
  };
}

type Routes = Record<string, (init?: RequestInit) => Response>;

// Most tests are about one state, so an empty membership list is the default
const DEFAULT_ROUTES: Routes = {
  "GET /api/me/memberships": () => json([]),
};

// Matches on method + path, e.g. "GET /api/societies/chess-id"
function backend(routes: Routes) {
  fetchMock.mockImplementation(async (input, init) => {
    const key = `${init?.method ?? "GET"} ${String(input)}`;
    const route = routes[key] ?? DEFAULT_ROUTES[key];
    return route ? route(init) : json({}, 404);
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

test("shows the society's details and executives", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([]),
  });

  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByRole("heading", { name: "Chess Society" }),
  ).toBeDefined();
  expect(screen.getByText("Special interest · Active society")).toBeDefined();
  expect(screen.getByText("Weekly games and tournaments.")).toBeDefined();
  expect(screen.getByText("President")).toBeDefined();
  expect(screen.getByText("Emma")).toBeDefined();
  expect(screen.getByText("Member list is private")).toBeDefined();
  expect(fetchMock).toHaveBeenCalledWith(
    "/api/societies/chess-id",
    expect.objectContaining({ credentials: "same-origin" }),
  );
});

test("says so when a society has no executives", async () => {
  backend({
    "GET /api/societies/coding-id": () =>
      json({
        id: "coding-id",
        slug: "coding",
        name: "Coding Society",
        description: "Hackathons.",
        category: null,
        executives: [],
        links: [],
      }),
    "GET /api/me/applications": () => json([]),
  });

  render(<SocietyDetail societyId="coding-id" />);

  expect(await screen.findByText("No executives listed yet.")).toBeDefined();
  expect(screen.getByText("Uncategorised · Active society")).toBeDefined();
});

test("shows a not-found message for a missing or unapproved society", async () => {
  backend({ "GET /api/me/applications": () => json([]) });

  render(<SocietyDetail societyId="missing" />);

  expect(
    await screen.findByText(
      "This society doesn't exist or isn't open to new members.",
    ),
  ).toBeDefined();
});

test("applying creates a pending application and confirms it", async () => {
  let posted: RequestInit | undefined;
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([]),
    "POST /api/societies/chess-id/applications": (init) => {
      posted = init;
      return json(application("PENDING"), 201);
    },
  });
  render(<SocietyDetail societyId="chess-id" />);

  const apply = await screen.findByRole("button", { name: "Apply to join" });
  await vi.waitFor(() => expect(apply.hasAttribute("disabled")).toBe(false));
  fireEvent.click(apply);

  expect(
    await screen.findByRole("heading", { name: "Application submitted" }),
  ).toBeDefined();
  expect(
    screen.getByText(
      "Your application to Chess Society is Pending. Track its status on your dashboard.",
    ),
  ).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: "View my applications" })
      .getAttribute("href"),
  ).toBe("/dashboard");
  // Sent with the CSRF token
  expect(new Headers(posted?.headers).get("X-XSRF-TOKEN")).toBe("token-123");
  // Behind the dialog the panel already shows the pending state
  expect(screen.getByText("Application pending")).toBeDefined();
});

test("a pending application cannot be sent again", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("PENDING")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "You applied on 2 Oct 2026. You cannot apply again while it is pending.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Application pending")).toBeDefined();
  expect(
    screen
      .getByRole("button", { name: "Apply to join" })
      .hasAttribute("disabled"),
  ).toBe(true);
});

test("an active member cannot apply and sees when their membership ends", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/me/memberships": () => json([membership("ACTIVE")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "You are a member of this society until 31 Dec 2026.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Member")).toBeDefined();
  expect(
    screen
      .getByRole("button", { name: "Apply to join" })
      .hasAttribute("disabled"),
  ).toBe(true);
});

test("an expired member can apply to renew", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/me/memberships": () => json([membership("EXPIRED")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "Your membership expired on 31 Dec 2026. Apply again to rejoin this society.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Expired")).toBeDefined();
  const renew = screen.getByRole("button", { name: "Apply to rejoin" });
  await vi.waitFor(() => expect(renew.hasAttribute("disabled")).toBe(false));
});

test("a revoked member is told so and can apply again", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/me/memberships": () => json([membership("REVOKED")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "Your membership was revoked by the society's executives. You can apply again.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Revoked")).toBeDefined();
});

test("a pending renewal shows as pending, not expired", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("PENDING")]),
    "GET /api/me/memberships": () => json([membership("EXPIRED")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(await screen.findByText("Application pending")).toBeDefined();
  expect(screen.queryByText("Expired")).toBeNull();
});

test("a rejected application can be followed by a new one", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("REJECTED")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "Your last application was not approved. You can apply again.",
    ),
  ).toBeDefined();
  expect(
    screen
      .getByRole("button", { name: "Apply to join" })
      .hasAttribute("disabled"),
  ).toBe(false);
});

test("a refused application explains why and shows the current state", async () => {
  let checks = 0;
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    // Empty on load, then pending once the backend has refused the duplicate
    "GET /api/me/applications": () =>
      json(checks++ === 0 ? [] : [application("PENDING")]),
    "POST /api/societies/chess-id/applications": () =>
      json({ status: 409, code: "CONFLICT" }, 409),
  });
  render(<SocietyDetail societyId="chess-id" />);

  const apply = await screen.findByRole("button", { name: "Apply to join" });
  await vi.waitFor(() => expect(apply.hasAttribute("disabled")).toBe(false));
  fireEvent.click(apply);

  expect(
    await screen.findByText(
      "You already have a pending application or an active membership for this society.",
    ),
  ).toBeDefined();
  expect(await screen.findByText("Application pending")).toBeDefined();
  expect(screen.queryByRole("dialog")).toBeNull();
});

test("a failed membership check pauses applying until it is retried", async () => {
  let checks = 0;
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/me/memberships": () =>
      checks++ === 0
        ? json({ status: 500 }, 500)
        : json([membership("ACTIVE")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "We couldn't check your membership for this society, so applying is paused.",
    ),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Apply to join" })).toBeNull();

  fireEvent.click(screen.getByRole("button", { name: "Try again" }));

  expect(
    await screen.findByText(
      "You are a member of this society until 31 Dec 2026.",
    ),
  ).toBeDefined();
});

test("a failed application check also pauses applying", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json({ status: 500 }, 500),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(
      "We couldn't check your membership for this society, so applying is paused.",
    ),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Apply to join" })).toBeNull();
});

test("an open page shows the membership as expired once it ends", async () => {
  let checks = 0;
  const endsSoon = new Date(Date.now() + 200).toISOString();
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/me/memberships": () =>
      checks++ === 0
        ? json([{ ...membership("ACTIVE"), expiresAt: endsSoon }])
        : json([membership("EXPIRED")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText(/You are a member of this society until/),
  ).toBeDefined();
  expect(
    await screen.findByText(
      "Your membership expired on 31 Dec 2026. Apply again to rejoin this society.",
      {},
      { timeout: 3000 },
    ),
  ).toBeDefined();
});

test("returning to the page checks membership again", async () => {
  let checks = 0;
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([]),
    "GET /api/me/memberships": () =>
      json(checks++ === 0 ? [] : [membership("ACTIVE")]),
  });
  render(<SocietyDetail societyId="chess-id" />);

  await screen.findByText(
    "Open to all current UNSW students. Executives will review your application.",
  );
  fireEvent.focus(window);

  expect(
    await screen.findByText(
      "You are a member of this society until 31 Dec 2026.",
    ),
  ).toBeDefined();
});

test("members see the society's votes on its page", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/societies/chess-id/votes": () =>
      json([
        {
          voteId: "v-1",
          societyId: "chess-id",
          title: "Who should be president?",
          description: "",
          opensAt: "2020-01-01T00:00:00Z",
          closesAt: "2020-01-08T00:00:00Z",
          eligibilityCutoff: "2020-01-01T00:00:00Z",
          status: "OPEN",
          options: [
            { optionId: "o-1", label: "Emma", position: 1 },
            { optionId: "o-2", label: "Alice", position: 2 },
          ],
          ballotCount: 2,
        },
      ]),
  });

  render(<SocietyDetail societyId="chess-id" />);

  expect(await screen.findByText("Who should be president?")).toBeDefined();
  expect(screen.getByText("Closed")).toBeDefined();
});

test("an open vote on the society page takes a ballot", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/societies/chess-id/votes": () =>
      json([
        {
          voteId: "v-1",
          societyId: "chess-id",
          title: "Who should be president?",
          description: "",
          opensAt: "2020-01-01T00:00:00Z",
          closesAt: "2099-01-08T00:00:00Z",
          eligibilityCutoff: "2020-01-01T00:00:00Z",
          status: "OPEN",
          options: [
            { optionId: "o-1", label: "Emma", position: 1 },
            { optionId: "o-2", label: "Alice", position: 2 },
          ],
          ballotCount: 0,
        },
      ]),
    "GET /api/societies/chess-id/votes/v-1/ballot": () =>
      json({ voteId: "v-1", voted: false, castAt: null }),
  });

  render(<SocietyDetail societyId="chess-id" />);

  expect(await screen.findByLabelText("Emma")).toBeDefined();
  expect(screen.getByRole("button", { name: "Cast vote" })).toBeDefined();
});

test("a closed vote on the society page shows its results", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([application("APPROVED")]),
    "GET /api/societies/chess-id/votes": () =>
      json([
        {
          voteId: "v-1",
          societyId: "chess-id",
          title: "Who should be president?",
          description: "",
          opensAt: "2020-01-01T00:00:00Z",
          closesAt: "2020-01-08T00:00:00Z",
          eligibilityCutoff: "2020-01-01T00:00:00Z",
          status: "CLOSED",
          options: [
            { optionId: "o-1", label: "Emma", position: 1 },
            { optionId: "o-2", label: "Alice", position: 2 },
          ],
          ballotCount: 3,
        },
      ]),
    "GET /api/societies/chess-id/votes/v-1/results": () =>
      json({
        voteId: "v-1",
        title: "Who should be president?",
        closesAt: "2020-01-08T00:00:00Z",
        closed: true,
        totalBallots: 3,
        eligibleVoters: 12,
        turnout: 0.25,
        eligibleCountedAt: "2020-01-08T00:01:00Z",
        options: [
          { optionId: "o-1", label: "Emma", position: 1, votes: 2 },
          { optionId: "o-2", label: "Alice", position: 2, votes: 1 },
        ],
      }),
  });

  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByText("3 of 12 eligible members voted (25% turnout)"),
  ).toBeDefined();
  expect(screen.getByText("2 (67%)")).toBeDefined();
  expect(screen.queryByRole("button", { name: "Cast vote" })).toBeNull();
});

test("non-members don't see a votes section", async () => {
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([]),
    "GET /api/societies/chess-id/votes": () => json({}, 403),
  });

  render(<SocietyDetail societyId="chess-id" />);

  expect(await screen.findByText("Chess Society")).toBeDefined();
  expect(screen.queryByRole("heading", { name: "Votes" })).toBeNull();
});

test("lists upcoming events, each linking to its page, and leaves out ended ones", async () => {
  const day = 24 * 60 * 60 * 1000;
  const at = (days: number) => new Date(Date.now() + days * day).toISOString();
  const event = (eventId: string, title: string, startsIn: number) => ({
    eventId,
    societyId: "chess-id",
    title,
    location: "Library L5",
    startsAt: at(startsIn),
    endsAt: at(startsIn + 0.1),
    capacity: 20,
    eligibility: "ALL_STUDENTS",
    status: "PUBLISHED",
    registeredCount: 0,
    changedAt: null,
  });
  backend({
    "GET /api/societies/chess-id": () => json(CHESS),
    "GET /api/me/applications": () => json([]),
    "GET /api/societies/chess-id/events": () =>
      json([
        event("old", "Old tournament", -10),
        event("e-1", "Blitz night", 3),
      ]),
  });

  render(<SocietyDetail societyId="chess-id" />);

  const link = await screen.findByRole("link", { name: "Blitz night" });
  expect(link.getAttribute("href")).toBe("/societies/chess-id/events/e-1");
  expect(screen.queryByText("Old tournament")).toBeNull();
});
