import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { ApplicationsReview } from "../src/components/applications/ApplicationsReview";

const SOCIETY = "society-1";
const LIST_URL = `/api/societies/${SOCIETY}/applications`;
const ALEX = {
  applicationId: "app-1",
  displayName: "Alex N.",
  appliedAt: "2026-10-02T01:00:00Z",
};
const JAMIE = {
  applicationId: "app-2",
  displayName: "Jamie P.",
  appliedAt: "2026-10-01T01:00:00Z",
};
const MINE = [
  { societyId: SOCIETY, name: "UNSW Robotics Society", pendingApplications: 2 },
];

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

// Answers the two loads by URL and each decision with `decision`
function backend(applications: unknown, decision?: Response, listStatus = 200) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url === "/api/executive/societies") return json(MINE);
    if (url === LIST_URL) return json(applications, listStatus);
    return decision ?? new Response(null, { status: 500 });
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

async function confirm(action: "Approve" | "Reject", name: string) {
  fireEvent.click(
    await screen.findByRole("button", { name: `${action} ${name}` }),
  );
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: action }));
}

test("shows the society with its pending applications, name and date only", async () => {
  backend([ALEX, JAMIE]);

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(
    await screen.findByRole("heading", { name: "UNSW Robotics Society" }),
  ).toBeDefined();
  expect(screen.getByText("Alex N.")).toBeDefined();
  expect(screen.getByText("2 Oct 2026")).toBeDefined();
  expect(screen.getByRole("columnheader", { name: "Actions" })).toBeDefined();
});

test("approving says when the membership expires and sends the CSRF token", async () => {
  backend(
    [ALEX, JAMIE],
    json({ status: "ACTIVE", expiresAt: "2027-10-02T01:00:00Z" }),
  );
  render(<ApplicationsReview societyId={SOCIETY} />);

  fireEvent.click(
    await screen.findByRole("button", { name: "Approve Alex N." }),
  );
  expect(
    await screen.findByText(
      /Their membership becomes Active with an expiry of/,
    ),
  ).toBeDefined();
  fireEvent.click(
    within(screen.getByRole("dialog")).getByRole("button", { name: "Approve" }),
  );

  expect(
    await screen.findByText(
      "Alex N. approved · membership Active until 2 Oct 2027",
    ),
  ).toBeDefined();
  expect(screen.queryByRole("button", { name: "Approve Alex N." })).toBeNull();
  const decision = fetchMock.mock.calls.find(([url]) =>
    String(url).endsWith("/approve"),
  );
  expect(decision?.[0]).toBe(`${LIST_URL}/app-1/approve`);
  expect(new Headers(decision?.[1]?.headers).get("X-XSRF-TOKEN")).toBe(
    "token-123",
  );
});

test("rejecting keeps the row below the table with a Rejected badge", async () => {
  backend([ALEX, JAMIE], new Response(null, { status: 204 }));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Reject", "Jamie P.");

  expect(
    await screen.findByText("Jamie P. rejected · status Rejected"),
  ).toBeDefined();
  const decided = screen.getByRole("list", { name: "Decided just now" });
  expect(within(decided).getByText("Jamie P.")).toBeDefined();
  expect(within(decided).getByText("Rejected")).toBeDefined();
  expect(screen.getByRole("button", { name: "Approve Alex N." })).toBeDefined();
});

test("an application another executive already decided is removed with a warning", async () => {
  backend([ALEX], json({}, 409));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Approve", "Alex N.");

  expect(
    await screen.findByText(/already decided by another executive/),
  ).toBeDefined();
  expect(screen.getByText("No pending applications")).toBeDefined();
});

test("a failed decision keeps the row and says so", async () => {
  backend([JAMIE], json({}, 500));
  render(<ApplicationsReview societyId={SOCIETY} />);

  await confirm("Reject", "Jamie P.");

  expect(
    await screen.findByText("Unable to reject this application. Try again."),
  ).toBeDefined();
  expect(screen.getByRole("button", { name: "Reject Jamie P." })).toBeDefined();
});

test("an executive of another society gets the access denied panel", async () => {
  backend({}, undefined, 403);

  render(<ApplicationsReview societyId={SOCIETY} />);

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: "Back to my society" })
      .getAttribute("href"),
  ).toBe("/my-society");
});
