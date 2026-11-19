import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
  within,
} from "@testing-library/react";
import { MyData } from "../src/components/dashboard/MyData";
import { RECORD_KINDS } from "../src/lib/my-data";

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function stored(overrides: Record<string, unknown> = {}) {
  return {
    account: {
      displayName: "Emma",
      studentIdentifier: "z0000003",
      email: null,
      status: "ACTIVE",
      createdAt: "2026-11-04T00:00:00Z",
    },
    roles: [
      { role: "EXECUTIVE", societyName: "Chess Society", title: "President" },
      { role: "STUDENT", societyName: null, title: null },
    ],
    records: RECORD_KINDS.map((kind) => ({
      kind,
      count: kind === "VOTE_PARTICIPATIONS" ? 2 : 0,
    })),
    ...overrides,
  };
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

test("shows the stored account details, roles and every kind of record", async () => {
  fetchMock.mockResolvedValue(json(stored()));
  render(<MyData />);

  expect(await screen.findByText("z0000003")).toBeDefined();
  expect(screen.getByText("Emma")).toBeDefined();
  expect(screen.getByText("Not collected")).toBeDefined();
  expect(screen.getByText("Active")).toBeDefined();
  expect(
    screen.getByText("Executive, Chess Society (President); Student"),
  ).toBeDefined();
  expect(String(fetchMock.mock.calls[0][0])).toBe("/api/me/data");

  const rows = screen.getAllByRole("row").slice(1);
  expect(rows).toHaveLength(RECORD_KINDS.length);
  const votes = rows.find((row) =>
    within(row).queryByText("Votes you took part in"),
  )!;
  expect(within(votes).getByText("2")).toBeDefined();
  expect(within(votes).getByText(/not how you voted/)).toBeDefined();
  expect(screen.getByText(/how you voted, and any credential details/));
  expect(
    screen.getByText(/Not counted here: reviews, approvals and revocations/),
  );
});

test("shows a stored email when the account has a real one", async () => {
  fetchMock.mockResolvedValue(
    json(
      stored({
        account: { ...stored().account, email: "emma@example.test" },
      }),
    ),
  );
  render(<MyData />);

  expect(await screen.findByText("emma@example.test")).toBeDefined();
});

test("a record kind this page doesn't know yet is skipped, not an error", async () => {
  fetchMock.mockResolvedValue(
    json(
      stored({
        records: [
          { kind: "MEMBERSHIPS", count: 1 },
          { kind: "MEMBERSHIP_TERMS", count: 2 },
        ],
      }),
    ),
  );
  render(<MyData />);

  expect(await screen.findByText("Memberships")).toBeDefined();
  expect(screen.getAllByRole("row")).toHaveLength(2);
});

test("a malformed answer shows an error with a way to try again", async () => {
  fetchMock.mockResolvedValueOnce(
    json(stored({ records: [{ kind: "MEMBERSHIPS", count: -1 }] })),
  );
  render(<MyData />);

  expect(
    await screen.findByText(/We couldn't load the data we store about you/),
  ).toBeDefined();
  expect(screen.queryByRole("table")).toBeNull();

  fetchMock.mockResolvedValueOnce(json(stored()));
  fireEvent.click(screen.getByRole("button", { name: "Try again" }));
  expect(await screen.findByText("z0000003")).toBeDefined();
});

test("coming back to the tab loads the latest counts", async () => {
  fetchMock.mockResolvedValueOnce(json(stored()));
  render(<MyData />);
  await screen.findByText("z0000003");

  fetchMock.mockResolvedValueOnce(
    json(stored({ records: [{ kind: "EVENT_ATTENDANCE", count: 5 }] })),
  );
  act(() => {
    window.dispatchEvent(new Event("focus"));
  });

  expect(await screen.findByText("5")).toBeDefined();
});

test("returning to the tab fires two events but loads once", async () => {
  fetchMock.mockResolvedValue(json(stored()));
  render(<MyData />);
  await screen.findByText("z0000003");
  await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(1));

  // A browser delivers them as separate tasks, so each gets its own render
  act(() => {
    document.dispatchEvent(new Event("visibilitychange"));
  });
  act(() => {
    window.dispatchEvent(new Event("focus"));
  });

  await waitFor(() => expect(fetchMock).toHaveBeenCalledTimes(2));
  await new Promise((resolve) => setTimeout(resolve, 50));
  expect(fetchMock).toHaveBeenCalledTimes(2);
});

test("a failed background refresh keeps the counts but says they may be out of date", async () => {
  fetchMock.mockResolvedValueOnce(json(stored()));
  render(<MyData />);
  await screen.findByText("z0000003");

  fetchMock.mockRejectedValueOnce(new TypeError("Network lost"));
  act(() => {
    window.dispatchEvent(new Event("focus"));
  });

  expect(await screen.findByText(/may be out of date/)).toBeDefined();
  expect(screen.getByText("z0000003")).toBeDefined();

  fetchMock.mockResolvedValueOnce(json(stored()));
  fireEvent.click(screen.getByRole("button", { name: "Try again" }));
  await waitFor(() =>
    expect(screen.queryByText(/may be out of date/)).toBeNull(),
  );
  expect(screen.getByText("z0000003")).toBeDefined();
});
