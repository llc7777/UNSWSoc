import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen } from "@testing-library/react";
import { MySocieties } from "../src/components/applications/MySocieties";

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

test("links each society to its applications with the pending count", async () => {
  fetchMock.mockResolvedValueOnce(
    json([
      { societyId: "chess-id", name: "Chess Society", pendingApplications: 2 },
      {
        societyId: "coding-id",
        name: "Coding Society",
        pendingApplications: 0,
      },
    ]),
  );

  render(<MySocieties />);

  expect(await screen.findByText("Chess Society")).toBeDefined();
  expect(screen.getByText("2 applications waiting")).toBeDefined();
  expect(screen.getByText("No applications waiting")).toBeDefined();
  const links = screen.getAllByRole("link", { name: "Review applications" });
  expect(links.map((link) => link.getAttribute("href"))).toEqual([
    "/my-society/chess-id/applications",
    "/my-society/coding-id/applications",
  ]);
  expect(fetchMock.mock.calls[0][0]).toBe("/api/executive/societies");
});

test("someone who runs no society is told so", async () => {
  fetchMock.mockResolvedValueOnce(json([]));

  render(<MySocieties />);

  expect(await screen.findByText("You don't run a society yet")).toBeDefined();
});

test("a signed-out visitor is asked to sign in", async () => {
  fetchMock.mockResolvedValueOnce(json({}, 401));

  render(<MySocieties />);

  expect(
    await screen.findByText("Sign in to see the societies you run."),
  ).toBeDefined();
});
