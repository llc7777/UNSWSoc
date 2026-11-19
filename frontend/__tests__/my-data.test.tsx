import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen, within } from "@testing-library/react";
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

test("an unexpected answer shows an error instead of a partial list", async () => {
  fetchMock.mockResolvedValue(
    json(stored({ records: [{ kind: "SECRET_THINGS", count: 1 }] })),
  );
  render(<MyData />);

  expect(
    await screen.findByText(/We couldn't load the data we store about you/),
  ).toBeDefined();
  expect(screen.queryByRole("table")).toBeNull();
});
