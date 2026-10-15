import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  waitFor,
} from "@testing-library/react";
import { SocietyDirectory } from "../src/components/societies/SocietyDirectory";

const CHESS = {
  id: "chess-id",
  slug: "chess",
  name: "Chess Society",
  description: "Weekly games and tournaments.",
  category: "SPECIAL_INTEREST",
};
const CODING = {
  id: "coding-id",
  slug: "coding",
  name: "Coding Society",
  description: "Hackathons and workshops.",
  category: "FACULTY",
};

const fetchMock = vi.fn<typeof fetch>();

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function page(content: unknown[], pageNumber = 0, totalPages = 1) {
  return json({
    content,
    page: pageNumber,
    size: 12,
    totalElements: totalPages > 1 ? 24 : content.length,
    totalPages,
  });
}

// The URL of the nth fetch call, as a URL object for easy param checks
function requestedUrl(call: number) {
  return new URL(String(fetchMock.mock.calls[call][0]), "http://localhost");
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

test("shows a card for each society with its category label", async () => {
  fetchMock.mockResolvedValue(page([CHESS, CODING]));

  render(<SocietyDirectory />);

  expect(await screen.findByText("Chess Society")).toBeDefined();
  expect(screen.getByText("Coding Society")).toBeDefined();
  expect(screen.getAllByText("Special interest").length).toBeGreaterThan(0);
  expect(screen.getByText("2 societies")).toBeDefined();
  expect(requestedUrl(0).pathname).toBe("/api/societies");
  expect(requestedUrl(0).searchParams.get("page")).toBe("0");
});

test("searching asks the backend for matching names", async () => {
  fetchMock.mockResolvedValue(page([CHESS]));
  render(<SocietyDirectory />);
  await screen.findByText("Chess Society");

  fireEvent.change(screen.getByLabelText("Search societies"), {
    target: { value: "  chess " },
  });

  await waitFor(() =>
    expect(
      fetchMock.mock.calls.some(
        (_, call) => requestedUrl(call).searchParams.get("search") === "chess",
      ),
    ).toBe(true),
  );
});

test("choosing a category filters by it", async () => {
  fetchMock.mockResolvedValue(page([CHESS]));
  render(<SocietyDirectory />);
  await screen.findByText("Chess Society");

  fireEvent.click(screen.getByRole("button", { name: "Sport" }));

  await waitFor(() =>
    expect(
      requestedUrl(fetchMock.mock.calls.length - 1).searchParams.get(
        "category",
      ),
    ).toBe("SPORT"),
  );
  expect(
    screen.getByRole("button", { name: "Sport" }).getAttribute("aria-pressed"),
  ).toBe("true");
});

test("next page asks for the following page", async () => {
  fetchMock.mockResolvedValue(page([CHESS], 0, 2));
  render(<SocietyDirectory />);
  await screen.findByText("Page 1 of 2");

  fireEvent.click(screen.getByRole("button", { name: "Next" }));

  await waitFor(() =>
    expect(
      requestedUrl(fetchMock.mock.calls.length - 1).searchParams.get("page"),
    ).toBe("1"),
  );
});

test("shows an empty state when nothing matches", async () => {
  fetchMock.mockResolvedValue(page([]));

  render(<SocietyDirectory />);

  expect(await screen.findByText("No societies found")).toBeDefined();
});

test("shows an error when societies can't be loaded", async () => {
  fetchMock.mockResolvedValue(json({}, 500));

  render(<SocietyDirectory />);

  expect(
    await screen.findByText(
      "We couldn't load societies. Refresh the page to try again.",
    ),
  ).toBeDefined();
});
