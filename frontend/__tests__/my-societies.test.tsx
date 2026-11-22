import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, render, screen, waitFor } from "@testing-library/react";
import { MySocieties } from "../src/components/applications/MySocieties";

// The real router is the same object on every render, so the mock is too
const { router, replace } = vi.hoisted(() => {
  const replace = vi.fn();
  return { router: { replace }, replace };
});
vi.mock("next/navigation", () => ({ useRouter: () => router }));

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
  replace.mockReset();
  vi.unstubAllGlobals();
});

test("someone who runs one society goes straight to its page", async () => {
  fetchMock.mockResolvedValueOnce(
    json([
      { societyId: "chess-id", name: "Chess Society", pendingApplications: 2 },
    ]),
  );

  render(<MySocieties />);

  await waitFor(() =>
    expect(replace).toHaveBeenCalledWith("/my-society/chess-id/applications"),
  );
  expect(fetchMock.mock.calls[0][0]).toBe("/api/executive/societies");
});

test("someone who runs several societies picks one", async () => {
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
  expect(replace).not.toHaveBeenCalled();
  expect(
    screen.getAllByRole("link", { name: "Edit society page" })
      .map((link) => link.getAttribute("href")),
  ).toEqual([
    "/my-society/chess-id/edit",
    "/my-society/coding-id/edit",
  ]);
});

test("someone who runs no society is told so", async () => {
  fetchMock.mockResolvedValueOnce(json([]));

  render(<MySocieties />);

  expect(await screen.findByText("You don't run a society yet")).toBeDefined();
});

test("a signed-out visitor is asked to sign in", async () => {
  fetchMock.mockResolvedValueOnce(json({}, 401));

  render(<MySocieties />);

  expect(await screen.findByText("Sign in required")).toBeDefined();
});

test("a suspended society says so instead of its waiting applications", async () => {
  fetchMock.mockResolvedValueOnce(
    json([
      {
        societyId: "chess-id",
        name: "Chess Society",
        pendingApplications: 2,
        status: "SUSPENDED",
        suspensionReason: "Breach",
      },
      {
        societyId: "coding-id",
        name: "Coding Society",
        pendingApplications: 1,
        status: "APPROVED",
        suspensionReason: null,
      },
    ]),
  );

  render(<MySocieties />);

  expect(await screen.findByText("Suspended by an admin")).toBeDefined();
  expect(screen.queryByText("2 applications waiting")).toBeNull();
  expect(screen.getByText("1 application waiting")).toBeDefined();
});
