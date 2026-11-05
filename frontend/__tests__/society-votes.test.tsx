import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { SocietyVotes } from "../src/components/votes/SocietyVotes";

const SOCIETY = "society-1";
const VOTES = `/api/societies/${SOCIETY}/votes`;
const MINE = [
  { societyId: SOCIETY, name: "UNSW Robotics Society", pendingApplications: 0 },
];
const DAY = 24 * 60 * 60 * 1000;
const iso = (offsetDays: number) =>
  new Date(Date.now() + offsetDays * DAY).toISOString();

function vote(
  title: string,
  opensIn: number,
  closesIn: number,
  ballotCount = 0,
) {
  return {
    voteId: title,
    societyId: SOCIETY,
    title,
    description: "",
    opensAt: iso(opensIn),
    closesAt: iso(closesIn),
    eligibilityCutoff: iso(opensIn - 1),
    status: "OPEN",
    options: [
      { optionId: `${title}-1`, label: "Yes", position: 1 },
      { optionId: `${title}-2`, label: "No", position: 2 },
    ],
    ballotCount,
  };
}

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function backend({
  votes = [] as unknown[],
  mine = MINE as unknown[],
  created,
  updated,
}: {
  votes?: unknown[];
  mine?: unknown[];
  created?: Response;
  updated?: Response;
}) {
  fetchMock.mockImplementation(async (input, init) => {
    const url = String(input);
    if (init?.method === "POST")
      return created ?? new Response(null, { status: 500 });
    if (init?.method === "PUT")
      return updated ?? new Response(null, { status: 500 });
    if (url === "/api/executive/societies") return json(mine);
    if (url === VOTES) return json(votes);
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

function fill(label: string, value: string) {
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
}

test("lists the society's votes as upcoming, open or closed from their times", async () => {
  backend({
    votes: [
      vote("Next motion", 2, 4),
      vote("President", -1, 1),
      vote("Old motion", -10, -5),
    ],
  });

  render(<SocietyVotes societyId={SOCIETY} />);

  const rows = await screen.findAllByRole("row");
  expect(within(rows[1]).getByText("Next motion")).toBeDefined();
  expect(within(rows[1]).getByText("Upcoming")).toBeDefined();
  expect(within(rows[2]).getByText("Open")).toBeDefined();
  expect(within(rows[3]).getByText("Closed")).toBeDefined();
});

test("someone who doesn't run the society sees access denied", async () => {
  backend({ mine: [] });

  render(<SocietyVotes societyId={SOCIETY} />);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
});

test("the form explains what is missing before sending anything", async () => {
  backend({});
  render(<SocietyVotes societyId={SOCIETY} />);

  fireEvent.click(await screen.findByRole("button", { name: "Create vote" }));
  fill("Option 1", "Yes");
  fill("Option 2", " yes ");
  fireEvent.click(
    within(screen.getByRole("form")).getByRole("button", {
      name: "Create vote",
    }),
  );

  expect(screen.getByText("Enter the question members vote on.")).toBeDefined();
  expect(screen.getByText("Each option must be different.")).toBeDefined();
  expect(fetchMock.mock.calls.some(([, init]) => init?.method === "POST")).toBe(
    false,
  );
});

test("creating a vote sends the CSRF token and adds it to the list", async () => {
  backend({ created: json(vote("President", -1, 1), 201) });
  render(<SocietyVotes societyId={SOCIETY} />);

  fireEvent.click(await screen.findByRole("button", { name: "Create vote" }));
  fill("Question", "President");
  fill("Opens", "2026-11-02T18:00");
  fill("Closes", "2026-11-03T18:00");
  fill("Eligibility cut-off", "2026-11-01T18:00");
  fill("Option 1", "Yes");
  fill("Option 2", "No");
  fireEvent.click(
    within(screen.getByRole("form")).getByRole("button", {
      name: "Create vote",
    }),
  );

  expect(await screen.findByText('"President" created')).toBeDefined();
  const [url, init] = fetchMock.mock.calls.find(
    ([, init]) => init?.method === "POST",
  )!;
  expect(url).toBe(VOTES);
  expect(new Headers(init?.headers).get("X-XSRF-TOKEN")).toBe("token-123");
  const body = JSON.parse(String(init?.body));
  expect(body.title).toBe("President");
  expect(body.options).toEqual(["Yes", "No"]);
  expect(body.opensAt).toBe(new Date("2026-11-02T18:00").toISOString());
  expect(screen.getByRole("cell", { name: "President" })).toBeDefined();
});

test("a refused vote keeps the form open with a reason", async () => {
  backend({ created: new Response(null, { status: 400 }) });
  render(<SocietyVotes societyId={SOCIETY} />);

  fireEvent.click(await screen.findByRole("button", { name: "Create vote" }));
  fill("Question", "President");
  fill("Opens", "2026-11-02T18:00");
  fill("Closes", "2026-11-03T18:00");
  fill("Eligibility cut-off", "2026-11-01T18:00");
  fill("Option 1", "Yes");
  fill("Option 2", "No");
  fireEvent.click(
    within(screen.getByRole("form")).getByRole("button", {
      name: "Create vote",
    }),
  );

  expect(
    await screen.findByText(/The vote wasn't saved. Check that it closes/),
  ).toBeDefined();
  expect(screen.getByRole("form")).toBeDefined();
});

test("a vote with ballots is locked and can't be edited", async () => {
  backend({ votes: [vote("President", -1, 1, 3)] });

  render(<SocietyVotes societyId={SOCIETY} />);

  expect(await screen.findByText("Locked · 3 votes cast")).toBeDefined();
  expect(screen.queryByRole("button", { name: "Edit President" })).toBeNull();
});

test("editing a vote fills the form and sends a PUT for that vote", async () => {
  const original = vote("President", 1, 3);
  backend({
    votes: [original],
    updated: json({ ...original, title: "President 2027" }),
  });
  render(<SocietyVotes societyId={SOCIETY} />);

  fireEvent.click(
    await screen.findByRole("button", { name: "Edit President" }),
  );
  expect((screen.getByLabelText("Question") as HTMLInputElement).value).toBe(
    "President",
  );
  expect((screen.getByLabelText("Option 2") as HTMLInputElement).value).toBe(
    "No",
  );
  fill("Question", "President 2027");
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

  expect(await screen.findByText('"President 2027" saved')).toBeDefined();
  const [url, init] = fetchMock.mock.calls.find(
    ([, init]) => init?.method === "PUT",
  )!;
  expect(url).toBe(`${VOTES}/President`);
  expect(JSON.parse(String(init?.body)).title).toBe("President 2027");
});

test("an edit that loses the race to the first ballot explains why", async () => {
  backend({
    votes: [vote("President", 1, 3)],
    updated: new Response(null, { status: 409 }),
  });
  render(<SocietyVotes societyId={SOCIETY} />);

  fireEvent.click(
    await screen.findByRole("button", { name: "Edit President" }),
  );
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

  expect(
    await screen.findByText(/Someone has already voted, so this vote can't/),
  ).toBeDefined();
});

test("a suspended society's executives are told why a vote can't be changed", async () => {
  backend({
    votes: [vote("President", 1, 3)],
    updated: json(
      { status: 409, code: "SOCIETY_SUSPENDED", message: "Suspended" },
      409,
    ),
  });
  render(<SocietyVotes societyId={SOCIETY} />);

  fireEvent.click(
    await screen.findByRole("button", { name: "Edit President" }),
  );
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));

  expect(
    await screen.findByText(/This society is suspended, so votes can't be/),
  ).toBeDefined();
});

test("a vote's badge moves from upcoming to open by itself when it opens", async () => {
  vi.useFakeTimers({ toFake: ["setInterval", "clearInterval", "Date"] });
  try {
    const opensSoon = {
      ...vote("President", 0, 2),
      opensAt: new Date(Date.now() + 10_000).toISOString(),
    };
    backend({ votes: [opensSoon] });
    render(<SocietyVotes societyId={SOCIETY} />);
    expect(await screen.findByText("Upcoming")).toBeDefined();

    act(() => {
      vi.advanceTimersByTime(31_000);
    });

    expect(screen.getByText("Open")).toBeDefined();
  } finally {
    vi.useRealTimers();
  }
});
