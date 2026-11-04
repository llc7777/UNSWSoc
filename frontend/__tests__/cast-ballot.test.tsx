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
const REQUEST_ID = "11111111-1111-4111-8111-111111111111";
const PROOFS = "POST /api/societies/chess-id/votes/v-1/proofs";
const PROOF_RESULT = `${PROOFS}/${REQUEST_ID}/result`;
const PROOF_SIMULATE = `${PROOFS}/${REQUEST_ID}/simulate`;

type Routes = Record<string, (init?: RequestInit) => Response>;

function backend(routes: Routes) {
  fetchMock.mockImplementation(async (input, init) => {
    const route = routes[`${init?.method ?? "GET"} ${String(input)}`];
    return route ? route(init) : json({}, 404);
  });
}

const proofRequest = () =>
  json({
    requestId: REQUEST_ID,
    walletUri: `urn:unswsoc:simulated-proof:${REQUEST_ID}`,
    requestedClaims: ["membership_id", "society_id", "member"],
    expiresAt: "2099-01-01T00:00:00Z",
    simulated: true,
  });

const proofResult =
  (status: string, reasonCode: string | null = null) =>
  () =>
    json({
      requestId: REQUEST_ID,
      status,
      reasonCode,
      simulated: true,
      verifiedAt: status === "VERIFIED" ? "2026-11-04T00:00:00Z" : null,
    });

// A test-mode wallet that confirms the voter's membership
const WALLET = {
  [PROOFS]: proofRequest,
  [PROOF_RESULT]: proofResult("PENDING"),
  [PROOF_SIMULATE]: proofResult("VERIFIED"),
};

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

async function proveMembership() {
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  fireEvent.click(
    await screen.findByRole("button", { name: "Valid credential" }),
  );
}

test("a member chooses an option, confirms and has voted", async () => {
  backend({ ...WALLET, [BALLOT]: notVoted, [CAST]: () => voted() });
  renderBallot();

  const cast = await screen.findByRole("button", { name: "Cast vote" });
  expect(cast.hasAttribute("disabled")).toBe(true);
  fireEvent.click(screen.getByLabelText("Alice"));
  await proveMembership();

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
  // The backend refuses before asking the wallet anything
  backend({
    [BALLOT]: notVoted,
    [PROOFS]: () => json({ status: 403, code: "JOINED_AFTER_CUTOFF" }, 403),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));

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
    [PROOFS]: () => json({ status: 409, code: "ALREADY_VOTED" }, 409),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));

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
  // Refused when the membership check starts, before the confirm step
  backend({
    [BALLOT]: notVoted,
    [PROOFS]: () => json({ status, code }, status),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));

  expect(await screen.findByText(message)).toBeDefined();
});

test("a refused credential explains why and casts nothing", async () => {
  backend({
    ...WALLET,
    [BALLOT]: notVoted,
    [PROOF_SIMULATE]: proofResult("REFUSED", "FRESHNESS_CHECK_FAILED"),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  fireEvent.click(
    await screen.findByRole("button", {
      name: "Fails validity/freshness check",
    }),
  );

  expect(
    await screen.findByText("Credential validity or freshness check failed."),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Try again" })).toBeDefined();
  expect(
    fetchMock.mock.calls.some(([url]) => String(url).endsWith("/ballots")),
  ).toBe(false);
});

test("a proof that runs out before confirming asks for the credential again", async () => {
  backend({
    ...WALLET,
    [BALLOT]: notVoted,
    [CAST]: () => json({ status: 428 }, 428),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  await proveMembership();
  fireEvent.click(await screen.findByRole("button", { name: "Confirm vote" }));

  expect(
    await screen.findByText(
      "Your membership check ran out before you confirmed. Show your credential again.",
    ),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Cast vote" })).toBeDefined();
});

const realProofRequest = (expiresAt: string) => () =>
  json({
    requestId: REQUEST_ID,
    walletUri: "https://wallet.example.test/present",
    requestedClaims: ["membership_id", "society_id", "member"],
    expiresAt,
    simulated: false,
  });

test("a refusal while waiting for the wallet stops waiting and says why", async () => {
  backend({
    [BALLOT]: notVoted,
    [PROOFS]: realProofRequest("2099-01-01T00:00:00Z"),
    [PROOF_RESULT]: () =>
      json({ status: 403, code: "MEMBERSHIP_REVOKED" }, 403),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));

  expect(
    await screen.findByText(
      "Your membership has been revoked, so you can't vote in this society.",
    ),
  ).toBeDefined();
  expect(screen.queryByText("Waiting for your wallet...")).toBeNull();
});

test("a wallet that never answers ends with a way to start again", async () => {
  backend({
    [BALLOT]: notVoted,
    [PROOFS]: realProofRequest("2000-01-01T00:00:00Z"),
    [PROOF_RESULT]: proofResult("PENDING"),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));

  expect(
    await screen.findByText("The membership check expired. Start it again."),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Try again" })).toBeDefined();
});

test("a ballot that fails to save can be confirmed again without the wallet", async () => {
  let casts = 0;
  backend({
    ...WALLET,
    [BALLOT]: notVoted,
    [CAST]: () => (casts++ === 0 ? json({ status: 500 }, 500) : voted()),
  });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  await proveMembership();
  fireEvent.click(await screen.findByRole("button", { name: "Confirm vote" }));
  expect(
    await screen.findByText("We couldn't record your vote. Try again."),
  ).toBeDefined();

  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  fireEvent.click(await screen.findByRole("button", { name: "Confirm vote" }));

  expect(await screen.findByText("You've voted")).toBeDefined();
  expect(
    fetchMock.mock.calls.filter(([url]) => String(url).endsWith("/simulate")),
  ).toHaveLength(1);
});

test("a parent re-render doesn't restart the membership check", async () => {
  backend({ ...WALLET, [BALLOT]: notVoted });
  const { rerender } = render(<CastBallot societyId="chess-id" vote={VOTE} />);

  fireEvent.click(await screen.findByLabelText("Emma"));
  fireEvent.click(screen.getByRole("button", { name: "Cast vote" }));
  await screen.findByRole("button", { name: "Valid credential" });

  // Same vote, new object: what a refreshed vote list hands down
  rerender(<CastBallot societyId="chess-id" vote={{ ...VOTE }} />);
  await screen.findByRole("button", { name: "Valid credential" });

  const starts = fetchMock.mock.calls.filter(
    ([url, init]) => String(url).endsWith("/proofs") && init?.method === "POST",
  );
  expect(starts).toHaveLength(1);
});

test("in test mode the outcome buttons answer without a background poll", async () => {
  backend({ ...WALLET, [BALLOT]: notVoted });
  renderBallot();

  fireEvent.click(await screen.findByLabelText("Emma"));
  await proveMembership();
  await screen.findByRole("button", { name: "Confirm vote" });

  expect(
    fetchMock.mock.calls.some(([url]) => String(url).endsWith("/result")),
  ).toBe(false);
});
