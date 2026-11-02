import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { cleanup, fireEvent, render, screen } from "@testing-library/react";
import { EditSocietyProfile } from "../src/components/societies/EditSocietyProfile";
import { SocietyDetail } from "../src/components/societies/SocietyDetail";
import type { SocietyDetailResponse } from "../src/lib/types";

const fetchMock = vi.fn<typeof fetch>();
const ENDPOINT = "/api/executive/societies/chess-id/profile";
const CHESS: SocietyDetailResponse = {
  id: "chess-id",
  slug: "chess",
  name: "Chess Society",
  description: "Weekly games and tournaments.",
  category: "SPECIAL_INTEREST",
  executives: [{ title: "President", displayName: "Emma" }],
  links: [{ label: "Website", url: "https://chess.example.test/" }],
};

function json(body: unknown, status = 200) {
  return new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });
}

function backend({ loadStatus = 200, saveStatus = 200 } = {}) {
  let society = { ...CHESS };
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input);
    if (path === ENDPOINT && init?.method === "PUT") {
      if (saveStatus !== 200) return json({}, saveStatus);
      society = { ...society, ...JSON.parse(String(init.body)) };
      return json(society);
    }
    if (path === ENDPOINT) return json(society, loadStatus);
    if (path === "/api/societies/chess-id") return json(society);
    if (path === "/api/me/applications" || path === "/api/me/memberships")
      return json([]);
    if (path === "/api/auth/csrf") return new Response(null, { status: 204 });
    return json({}, 404);
  });
}

function puts() {
  return fetchMock.mock.calls.filter(([, init]) => init?.method === "PUT");
}

async function edit() {
  render(<EditSocietyProfile societyId="chess-id" />);
  await screen.findByRole("heading", { name: "Edit Chess Society" });
}

function change(label: string, value: string) {
  fireEvent.change(screen.getByLabelText(label), { target: { value } });
}

function save() {
  fireEvent.click(screen.getByRole("button", { name: "Save changes" }));
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
  document.cookie = "XSRF-TOKEN=profile-token";
});

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

test("prefills the current description, category and links", async () => {
  backend();
  await edit();

  expect(
    (screen.getByLabelText("Description") as HTMLTextAreaElement).value,
  ).toBe(CHESS.description);
  expect((screen.getByLabelText("Category") as HTMLSelectElement).value).toBe(
    "SPECIAL_INTEREST",
  );
  expect(
    (screen.getByLabelText("Link 1 label") as HTMLInputElement).value,
  ).toBe("Website");
  expect((screen.getByLabelText("Link 1 URL") as HTMLInputElement).value).toBe(
    "https://chess.example.test/",
  );
});

test("changing societies never submits the previous society's draft to the new endpoint", async () => {
  let resolveCoding: (response: Response) => void = () => {};
  const codingResponse = new Promise<Response>((resolve) => {
    resolveCoding = resolve;
  });
  fetchMock.mockImplementation(async (input, init) => {
    const path = String(input);
    if (path === "/api/executive/societies/coding-id/profile") {
      return init?.method === "PUT" ? json({}) : codingResponse;
    }
    if (path === "/api/auth/csrf") return new Response(null, { status: 204 });
    return json(CHESS);
  });
  const view = render(<EditSocietyProfile societyId="chess-id" />);
  await screen.findByRole("heading", { name: "Edit Chess Society" });
  change("Description", "Unsaved Chess changes");

  view.rerender(<EditSocietyProfile societyId="coding-id" />);
  expect(screen.queryByRole("button", { name: "Save changes" })).toBeNull();
  expect(screen.getByText("Loading your society page")).toBeDefined();
  resolveCoding(
    json({
      ...CHESS,
      id: "coding-id",
      name: "Coding Society",
      description: "Coding together.",
    }),
  );

  await screen.findByRole("heading", { name: "Edit Coding Society" });
  expect(
    (screen.getByLabelText("Description") as HTMLTextAreaElement).value,
  ).toBe("Coding together.");
  save();
  await screen.findByText("Society page saved");
  expect(puts()[0][0]).toBe("/api/executive/societies/coding-id/profile");
  expect(JSON.parse(String(puts()[0][1]?.body)).description).toBe(
    "Coding together.",
  );
});

test("saves all fields with CSRF protection and shows the changes on the public page", async () => {
  backend();
  await edit();
  change("Description", " Updated weekly games. ");
  change("Category", "SPORT");
  change("Link 1 label", " Events ");
  change("Link 1 URL", " https://chess.example.test/events ");
  save();

  expect(await screen.findByText("Society page saved")).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: "View society page" })
      .getAttribute("href"),
  ).toBe("/societies/chess-id");
  const [path, init] = puts()[0];
  expect(path).toBe(ENDPOINT);
  expect(new Headers(init?.headers).get("X-XSRF-TOKEN")).toBe("profile-token");
  expect(JSON.parse(String(init?.body))).toEqual({
    description: "Updated weekly games.",
    category: "SPORT",
    links: [{ label: "Events", url: "https://chess.example.test/events" }],
  });
  const paths = fetchMock.mock.calls.map(([url]) => String(url));
  expect(paths.indexOf("/api/auth/csrf")).toBeLessThan(
    paths.lastIndexOf(ENDPOINT),
  );

  cleanup();
  render(<SocietyDetail societyId="chess-id" />);
  expect(await screen.findByText("Updated weekly games.")).toBeDefined();
  expect(screen.getByText(/Sport.*Active society/)).toBeDefined();
  const link = screen.getByRole("link", { name: "Events" });
  expect(link.getAttribute("href")).toBe("https://chess.example.test/events");
  expect(link.getAttribute("rel")).toBe("noopener noreferrer");
});

test.each([401, 403, 404])(
  "a refused profile load (%s) never shows an editable form",
  async (loadStatus) => {
    backend({ loadStatus });
    render(<EditSocietyProfile societyId="chess-id" />);

    expect(await screen.findByRole("alert")).toBeDefined();
    expect(screen.queryByRole("button", { name: "Save changes" })).toBeNull();
    expect(puts()).toHaveLength(0);
    if (loadStatus === 403)
      expect(
        screen.getByText(/Only an executive of this society/),
      ).toBeDefined();
  },
);

test.each([403, 400, 500])(
  "a refused save (%s) keeps the draft and never claims success",
  async (saveStatus) => {
    backend({ saveStatus });
    await edit();
    change("Description", "My unsaved description");
    save();

    expect(await screen.findByRole("alert")).toBeDefined();
    expect(
      (screen.getByLabelText("Description") as HTMLTextAreaElement).value,
    ).toBe("My unsaved description");
    expect(screen.queryByText("Society page saved")).toBeNull();
    expect(puts()).toHaveLength(1);
  },
);

test("clearing links and category persists an empty list and null category", async () => {
  backend();
  await edit();
  fireEvent.click(screen.getByRole("button", { name: "Remove link 1" }));
  change("Category", "");
  save();

  await screen.findByText("Society page saved");
  expect(JSON.parse(String(puts()[0][1]?.body))).toMatchObject({
    category: null,
    links: [],
  });
  cleanup();
  render(<SocietyDetail societyId="chess-id" />);
  await screen.findByRole("heading", { name: "Chess Society" });
  expect(screen.queryByRole("link", { name: "Website" })).toBeNull();
  expect(screen.getByText(/Uncategorised.*Active society/)).toBeDefined();
});

test("blank descriptions fail locally without sending a mutation", async () => {
  backend();
  await edit();
  change("Description", "   ");
  save();

  expect(
    screen.getByText("Enter a description of up to 2,000 characters."),
  ).toBeDefined();
  expect(puts()).toHaveLength(0);
});

test.each([
  "javascript:alert(1)",
  "data:text/html,<script>alert(1)</script>",
  "ftp://chess.example.test/",
  "https://name:secret@chess.example.test/",
  "https://@chess.example.test/",
  "https:chess.example.test/",
  "https://chess.example.test\\@other.example.test/",
  "https://chess.example.test:0/",
  "/relative",
])("unsafe URL %s fails locally and keeps the draft", async (url) => {
  backend();
  await edit();
  change("Link 1 URL", url);
  save();

  expect(screen.getByText(/valid HTTP or HTTPS URL/)).toBeDefined();
  expect((screen.getByLabelText("Link 1 URL") as HTMLInputElement).value).toBe(
    url,
  );
  expect(puts()).toHaveLength(0);
});

test("a new link requires a label and URL, and at most five links can be added", async () => {
  backend();
  await edit();
  fireEvent.click(screen.getByRole("button", { name: "Add link" }));
  save();
  expect(screen.getByText(/each with a label/)).toBeDefined();
  expect(puts()).toHaveLength(0);
  for (let count = 2; count < 5; count++)
    fireEvent.click(screen.getByRole("button", { name: "Add link" }));
  expect(
    screen.getByRole("button", { name: "Add link" }).hasAttribute("disabled"),
  ).toBe(true);
  expect(screen.getAllByLabelText(/Link \d URL/)).toHaveLength(5);
});

test("public links are escaped and unsafe response URLs are not rendered", async () => {
  fetchMock.mockImplementation(async (input) => {
    if (String(input) === "/api/societies/chess-id")
      return json({
        ...CHESS,
        links: [
          {
            label: "<img src=x onerror=alert(1)>",
            url: "https://chess.example.test/",
          },
          { label: "Unsafe script", url: "javascript:alert(1)" },
          {
            label: "Embedded credentials",
            url: "https://name:secret@chess.example.test/",
          },
        ],
      });
    return json([]);
  });
  render(<SocietyDetail societyId="chess-id" />);

  expect(
    await screen.findByRole("link", { name: "<img src=x onerror=alert(1)>" }),
  ).toBeDefined();
  expect(screen.queryByRole("img")).toBeNull();
  expect(screen.queryByRole("link", { name: "Unsafe script" })).toBeNull();
  expect(
    screen.queryByRole("link", { name: "Embedded credentials" }),
  ).toBeNull();
});
