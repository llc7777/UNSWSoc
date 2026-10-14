import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { SocietyDetail } from "../src/components/societies/SocietyDetail";

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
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

test("shows the society's details and executives", async () => {
  fetchMock.mockResolvedValueOnce(
    json({
      id: "chess-id",
      slug: "chess",
      name: "Chess Society",
      description: "Weekly games and tournaments.",
      category: "SPECIAL_INTEREST",
      executives: [{ title: "President", displayName: "Emma" }],
    }),
  );

  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByRole("heading", { name: "Chess Society" }),
  ).toBeDefined();
  expect(screen.getByText("Special interest")).toBeDefined();
  expect(screen.getByText("Weekly games and tournaments.")).toBeDefined();
  expect(screen.getByText("President")).toBeDefined();
  expect(screen.getByText("Emma")).toBeDefined();
  expect(fetchMock).toHaveBeenCalledWith(
    "/api/societies/chess-id",
    expect.objectContaining({ credentials: "same-origin" }),
  );
});

test("says so when a society has no executives", async () => {
  fetchMock.mockResolvedValueOnce(
    json({
      id: "coding-id",
      slug: "coding",
      name: "Coding Society",
      description: "Hackathons.",
      category: null,
      executives: [],
    }),
  );

  render(<SocietyDetail societyId="coding-id" />);

  expect(await screen.findByText("No executives listed yet.")).toBeDefined();
  expect(screen.getByText("Uncategorised")).toBeDefined();
});

test("shows a not-found message for a missing or unapproved society", async () => {
  fetchMock.mockResolvedValueOnce(json({}, 404));

  render(<SocietyDetail societyId="missing" />);

  expect(
    await screen.findByText(
      "This society doesn't exist or isn't open to new members.",
    ),
  ).toBeDefined();
});
