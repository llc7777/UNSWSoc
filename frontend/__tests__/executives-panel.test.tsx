import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { ExecutivesPanel } from "../src/components/executives/ExecutivesPanel";

const SOCIETY = "society-1";
const BASE = `/api/societies/${SOCIETY}/executives`;
const PAT = {
  assignmentId: "a-1",
  displayName: "Pat P.",
  title: "President",
  you: true,
};
const SAM = {
  assignmentId: "a-2",
  displayName: "Sam S.",
  title: "Secretary",
  you: false,
};
const MAX = {
  membershipId: "m-1",
  displayName: "Max M.",
  joinedAt: "2026-08-14T01:00:00Z",
  expiresAt: "2026-12-31T12:59:59Z",
  status: "ACTIVE",
  revokedAt: null,
  revocationReason: null,
} as const;
const REVOKED = {
  ...MAX,
  membershipId: "m-2",
  displayName: "Rae R.",
  status: "REVOKED",
} as const;

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function backend({
  executives = [PAT, SAM] as unknown[],
  assigned,
  removed,
}: {
  executives?: unknown[];
  assigned?: Response;
  removed?: Response;
}) {
  fetchMock.mockImplementation(async (input, init) => {
    if (init?.method === "POST")
      return assigned ?? new Response(null, { status: 500 });
    if (init?.method === "DELETE")
      return removed ?? new Response(null, { status: 500 });
    if (String(input) === BASE) return json(executives);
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

test("lists the executives with their titles", async () => {
  backend({});

  render(<ExecutivesPanel societyId={SOCIETY} members={[MAX]} />);

  expect(await screen.findByText("Pat P. (you)")).toBeDefined();
  expect(screen.getByText("Secretary")).toBeDefined();
});

test("executives who aren't the president can't change roles", async () => {
  backend({
    executives: [
      { ...PAT, you: false },
      { ...SAM, you: true },
    ],
  });

  render(<ExecutivesPanel societyId={SOCIETY} members={[MAX]} />);

  expect(await screen.findByText("Sam S. (you)")).toBeDefined();
  expect(screen.queryByRole("button", { name: /Remove/ })).toBeNull();
  expect(screen.queryByRole("form")).toBeNull();
});

test("the president makes an active member an executive", async () => {
  backend({
    assigned: json(
      {
        assignmentId: "a-3",
        displayName: "Max M.",
        title: "Treasurer",
        you: false,
      },
      201,
    ),
  });
  render(<ExecutivesPanel societyId={SOCIETY} members={[MAX, REVOKED]} />);

  const member = await screen.findByLabelText("Member");
  expect(within(member).queryByText("Rae R.")).toBeNull();
  fireEvent.change(member, { target: { value: "m-1" } });
  fireEvent.change(screen.getByLabelText("Title"), {
    target: { value: " Treasurer " },
  });
  fireEvent.click(screen.getByRole("button", { name: "Assign role" }));

  expect(await screen.findByText("Treasurer")).toBeDefined();
  const [url, init] = fetchMock.mock.calls.find(
    ([, init]) => init?.method === "POST",
  )!;
  expect(url).toBe(BASE);
  expect(new Headers(init?.headers).get("X-XSRF-TOKEN")).toBe("token-123");
  expect(JSON.parse(String(init?.body))).toEqual({
    membershipId: "m-1",
    title: "Treasurer",
  });
});

test("removing an executive confirms first and takes them off the list", async () => {
  backend({ removed: new Response(null, { status: 204 }) });
  render(<ExecutivesPanel societyId={SOCIETY} members={[MAX]} />);

  fireEvent.click(await screen.findByRole("button", { name: "Remove Sam S." }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Remove" }));

  await screen.findByText("Pat P. (you)");
  await vi.waitFor(() => expect(screen.queryByText("Sam S.")).toBeNull());
  expect(
    fetchMock.mock.calls.some(
      ([url, init]) => init?.method === "DELETE" && url === `${BASE}/a-2`,
    ),
  ).toBe(true);
});

test("the last president can't be removed", async () => {
  backend({ removed: new Response(null, { status: 409 }) });
  render(<ExecutivesPanel societyId={SOCIETY} members={[MAX]} />);

  fireEvent.click(await screen.findByRole("button", { name: "Remove Pat P." }));
  const dialog = await screen.findByRole("dialog");
  fireEvent.click(within(dialog).getByRole("button", { name: "Remove" }));

  expect(
    await screen.findByText(
      "Pat P. is the only president. Assign another president first.",
    ),
  ).toBeDefined();
  expect(screen.getByText("Pat P. (you)")).toBeDefined();
});
