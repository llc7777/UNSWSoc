import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { CastBallot } from "../src/components/votes/CastBallot";
import type { VoteResponse } from "../src/lib/types";

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

const VOTE: VoteResponse = {
  voteId: "v-1",
  societyId: "chess-id",
  title: "Who should be president?",
  description: "",
  opensAt: "2026-11-01T00:00:00Z",
  closesAt: "2026-11-08T00:00:00Z",
  eligibilityCutoff: "2026-10-01T00:00:00Z",
  status: "OPEN",
  options: [
    { optionId: "o-1", label: "Emma", position: 1 },
    { optionId: "o-2", label: "Alice", position: 2 },
  ],
  ballotCount: 0,
};

const BALLOT = "GET /api/societies/chess-id/votes/v-1/ballot";
const CAST = "POST /api/societies/chess-id/votes/v-1/ballots";

type Routes = Record<string, (init?: RequestInit) => Response>;

function backend(routes: Routes) {
  fetchMock.mockImplementation(async (input, init) => {
    const route = routes[`${init?.method ?? "GET"} ${String(input)}`];
    return route ? route(init) : json({}, 404);
  });
}

const notVoted = () => json({ voteId: "v-1", voted: false, castAt: null });
const voted = () =>
  json({ voteId: "v-1", voted: true, castAt: "2026-11-04T00:00:00Z" });

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  document.cookie = "XSRF-TOKEN=token-123";
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

function renderBallot() {
  render(<CastBallot societyId="chess-id" vote={VOTE} />);
}

test("a member chooses an option, confirms and has voted", async () => {
  backend({ [BALLOT]: notVoted, [CAST]: () => voted() });
  renderBallot();

  const cast = await screen.findByRole("button", { name: "Cast vote" });
  expect(cast.hasAttribute("disabled")).toBe(true);
  fireEvent.click(screen.getByLabelText("Alice"));
  fireEvent.click(cast);

  expect(await screen.findByText(/You're voting for Alice/)).toBeDefined();
  fireEvent.click(screen.getByRole("button", { name: "Confirm vote" }));

  expect(await screen.findByText("You've voted")).toBeDefined();
  const posted = fetchMock.mock.calls.find(
    ([url, init]) =>
      String(url).endsWith("/ballots") && init?.method === "POST",
  );
  expect(JSON.parse(String(posted?.[1]?.body))).toEqual({ optionId: "o-2" });
  expect(new Headers(posted?.[1]?.headers).get("X-XSRF-TOKEN")).toBe(
    "token-123",
  );
});

test("someone who has already voted sees that instead of the ballot", async () => {
  backend({ [BALLOT]: voted });
  renderBallot();

  expect(await screen.findByText("You've voted")).toBeDefined();
  expect(screen.queryByLabelText("Emma")).toBeNull();
});

test("a member who joined after the cut-off is told why", async () => {
  backend({
    [BALLOT]: notVoted,
    [CAST]: () => json({ status: 403, code: "JOINED_AFTER_CUTOFF" }, 403),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  fireEvent.click(await screen.findByRole("button", { name: "Confirm vote" }));

  expect(
    await screen.findByText(
      "Only members who joined by 1 Oct 2026 can vote in this one.",
    ),
  ).toBeDefined();
});

test("voting in another tab first shows as voted here", async () => {
  let checks = 0;
  backend({
    [BALLOT]: () => (checks++ === 0 ? notVoted() : voted()),
    [CAST]: () => json({ status: 409, code: "ALREADY_VOTED" }, 409),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  fireEvent.click(await screen.findByRole("button", { name: "Confirm vote" }));

  expect(await screen.findByText("You've voted")).toBeDefined();
});

test("a failed check pauses the ballot until it is retried", async () => {
  let checks = 0;
  backend({
    [BALLOT]: () => (checks++ === 0 ? json({ status: 500 }, 500) : notVoted()),
  });
  renderBallot();

  expect(
    await screen.findByText("We couldn't check whether you've voted."),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Cast vote" })).toBeNull();

  fireEvent.click(screen.getByRole("button", { name: "Try again" }));

  expect(
    await screen.findByRole("button", { name: "Cast vote" }),
  ).toBeDefined();
});

test.each([
  [
    403,
    "MEMBERSHIP_EXPIRED",
    "Your membership has expired, so you can't vote in this one.",
  ],
  [
    403,
    "MEMBERSHIP_REVOKED",
    "Your membership has been revoked, so you can't vote in this society.",
  ],
  [
    403,
    "MEMBERSHIP_NOT_STARTED",
    "Your membership hasn't started yet. You can vote once it has.",
  ],
  [403, "NOT_A_MEMBER", "Only members of this society can vote."],
  [409, "VOTE_NOT_OPEN", "This vote isn't open any more."],
])("a %i %s refusal says why", async (status, code, message) => {
  backend({ [BALLOT]: notVoted, [CAST]: () => json({ status, code }, status) });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  fireEvent.click(await screen.findByRole("button", { name: "Confirm vote" }));

  expect(await screen.findByText(message)).toBeDefined();
});
