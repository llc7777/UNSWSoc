import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { VoteResults } from "../src/components/votes/VoteResults";

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

type Routes = Record<string, (init?: RequestInit) => Response>;

function backend(routes: Routes) {
  fetchMock.mockImplementation(async (input, init) => {
    const route = routes[`${init?.method ?? "GET"} ${String(input)}`];
    return route ? route(init) : json({}, 404);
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

const RESULTS = "GET /api/societies/chess-id/votes/v-1/results";

const results =
  (emma: number, alice: number, eligible = 10) =>
  () =>
    json({
      voteId: "v-1",
      title: "Who should be president?",
      closesAt: "2026-11-01T00:00:00Z",
      closed: true,
      totalBallots: emma + alice,
      eligibleVoters: eligible,
      turnout: eligible === 0 ? 0 : (emma + alice) / eligible,
      eligibleCountedAt: "2026-11-01T00:01:00Z",
      options: [
        { optionId: "o-1", label: "Emma", position: 1, votes: emma },
        { optionId: "o-2", label: "Alice", position: 2, votes: alice },
      ],
    });

function renderResults() {
  render(<VoteResults societyId="chess-id" voteId="v-1" />);
}

test("shows turnout and each option's votes and share", async () => {
  backend({ [RESULTS]: results(2, 1) });
  renderResults();

  expect(
    await screen.findByText("3 of 10 eligible members voted (30% turnout)"),
  ).toBeDefined();
  expect(screen.getByText("2 (67%)")).toBeDefined();
  expect(screen.getByText("1 (33%)")).toBeDefined();
});

test("a vote nobody voted in shows zero, not an error", async () => {
  backend({ [RESULTS]: results(0, 0) });
  renderResults();

  expect(
    await screen.findByText("0 of 10 eligible members voted (0% turnout)"),
  ).toBeDefined();
  expect(screen.getAllByText("0 (0%)")).toHaveLength(2);
});

test("results the backend isn't ready to show yet say so", async () => {
  backend({ [RESULTS]: () => json({ status: 409 }, 409) });
  renderResults();

  expect(
    await screen.findByText("Results will appear once the vote has closed."),
  ).toBeDefined();
});

test("a failed load can be retried", async () => {
  let loads = 0;
  backend({
    [RESULTS]: () =>
      loads++ === 0 ? json({ status: 500 }, 500) : results(2, 1)(),
  });
  renderResults();

  fireEvent.click(await screen.findByRole("button", { name: "Try again" }));

  expect(
    await screen.findByText("3 of 10 eligible members voted (30% turnout)"),
  ).toBeDefined();
});

test("a vote closed before eligible counts were saved shows no turnout", async () => {
  backend({
    [RESULTS]: () =>
      json({
        voteId: "v-1",
        title: "Who should be president?",
        closesAt: "2026-11-01T00:00:00Z",
        closed: true,
        totalBallots: 3,
        eligibleVoters: null,
        turnout: null,
        eligibleCountedAt: null,
        options: [
          { optionId: "o-1", label: "Emma", position: 1, votes: 2 },
          { optionId: "o-2", label: "Alice", position: 2, votes: 1 },
        ],
      }),
  });
  renderResults();

  expect(
    await screen.findByText(
      "3 votes cast. Turnout wasn't recorded for this vote.",
    ),
  ).toBeDefined();
  expect(screen.getByText("2 (67%)")).toBeDefined();
});

test("says when the eligible members were counted", async () => {
  backend({ [RESULTS]: results(2, 1) });
  renderResults();

  expect(await screen.findByText(/^Eligible members counted /)).toBeDefined();
});
