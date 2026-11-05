import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  cleanup,
  fireEvent,
  render,
  screen,
  within,
} from "@testing-library/react";
import { AttendanceExport } from "../src/components/events/AttendanceExport";

const SOCIETY = "robotics-id";
const EXPORT = `/api/societies/${SOCIETY}/events/e-1/attendance/export`;

const fetchMock = vi.fn<typeof fetch>();

const json = (body: unknown, status = 200) =>
  new Response(JSON.stringify(body), {
    status,
    headers: { "Content-Type": "application/json" },
  });

const ROBOTICS_NIGHT = {
  eventId: "e-1",
  eventTitle: "Robotics Build Night",
  eventSlug: "robotics-robotics-build-night-abc123",
  // 9:00 pm on Fri 16 Oct 2026 in Sydney
  endsAt: "2026-10-16T10:00:00Z",
  total: 2,
  attendees: [
    {
      displayName: "Alex N.",
      checkedInAt: "2026-10-16T07:04:00Z",
    },
    {
      displayName: "Sam K.",
      checkedInAt: "2026-10-16T06:55:00Z",
    },
  ],
};

function backend(data: Response, spreadsheet?: Response) {
  fetchMock.mockImplementation(async (input) => {
    const url = String(input);
    if (url === EXPORT) return data;
    if (url === `${EXPORT}.xlsx`)
      return spreadsheet ?? new Response(null, { status: 500 });
    return new Response(null, { status: 404 });
  });
}

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

// jsdom has no object URLs, so the download test adds them; they're put back afterwards
const { createObjectURL, revokeObjectURL } = URL;

afterEach(() => {
  cleanup();
  fetchMock.mockReset();
  vi.unstubAllGlobals();
  vi.restoreAllMocks();
  URL.createObjectURL = createObjectURL;
  URL.revokeObjectURL = revokeObjectURL;
});

const renderExport = () =>
  render(<AttendanceExport societyId={SOCIETY} eventId="e-1" />);

test("lists each verified attendee with their check-in time, and the total", async () => {
  backend(json(ROBOTICS_NIGHT));
  renderExport();

  expect(
    await screen.findByRole("heading", { name: "Attendance export" }),
  ).toBeDefined();
  expect(
    screen.getByText("Robotics Build Night · ended Fri 16 Oct, 9:00 pm"),
  ).toBeDefined();
  const rows = screen.getAllByRole("row").slice(1);
  expect(within(rows[0]).getByText("Alex N.")).toBeDefined();
  expect(within(rows[0]).getByText("6:04 pm")).toBeDefined();
  expect(within(rows[0]).getByText("Credential-verified")).toBeDefined();
  expect(within(rows[1]).getByText("5:55 pm")).toBeDefined();
  expect(
    screen.getByText(
      "Total verified attendees: 2. Only the fields Arc requires are exported.",
    ),
  ).toBeDefined();
  expect(
    screen
      .getByRole("link", { name: /Robotics Build Night/ })
      .getAttribute("href"),
  ).toBe(`/societies/${SOCIETY}/events/e-1`);
});

test("Export spreadsheet downloads the .xlsx with the event's name", async () => {
  backend(json(ROBOTICS_NIGHT), new Response("xlsx bytes", { status: 200 }));
  const created = vi.fn(() => "blob:attendance");
  const revoked = vi.fn();
  URL.createObjectURL = created;
  URL.revokeObjectURL = revoked;
  const clicked: string[] = [];
  vi.spyOn(HTMLAnchorElement.prototype, "click").mockImplementation(function (
    this: HTMLAnchorElement,
  ) {
    clicked.push(this.download);
  });
  renderExport();

  fireEvent.click(
    await screen.findByRole("button", { name: "Export spreadsheet (.xlsx)" }),
  );

  await vi.waitFor(() =>
    expect(clicked).toEqual([
      "robotics-robotics-build-night-abc123-attendance.xlsx",
    ]),
  );
  expect(fetchMock).toHaveBeenCalledWith(`${EXPORT}.xlsx`, expect.anything());
  expect(revoked).toHaveBeenCalledWith("blob:attendance");
});

test("a failed download says so", async () => {
  backend(json(ROBOTICS_NIGHT), new Response(null, { status: 500 }));
  renderExport();

  fireEvent.click(
    await screen.findByRole("button", { name: "Export spreadsheet (.xlsx)" }),
  );

  expect(
    await screen.findByText("The spreadsheet wasn't downloaded. Try again."),
  ).toBeDefined();
});

test("an event with no verified check-ins still offers the export", async () => {
  backend(json({ ...ROBOTICS_NIGHT, total: 0, attendees: [] }));
  renderExport();

  expect(await screen.findByText("No verified check-ins")).toBeDefined();
  expect(
    screen.getByRole("button", { name: "Export spreadsheet (.xlsx)" }),
  ).toBeDefined();
});

test("an event that hasn't ended can't be exported yet", async () => {
  backend(json({ status: 409, code: "EVENT_NOT_ENDED", message: "x" }, 409));
  renderExport();

  expect(await screen.findByText("This event hasn't ended yet")).toBeDefined();
  expect(
    screen.queryByRole("button", { name: "Export spreadsheet (.xlsx)" }),
  ).toBeNull();
});

test("someone who doesn't run the society sees access denied", async () => {
  backend(
    json({ status: 403, code: "NOT_SOCIETY_EXECUTIVE", message: "x" }, 403),
  );
  renderExport();

  expect(await screen.findByText("Access denied (403)")).toBeDefined();
});

test("a cancelled event says there's nothing to export", async () => {
  backend(json({ status: 409, code: "EVENT_CANCELLED", message: "x" }, 409));
  renderExport();

  expect(await screen.findByText("This event was cancelled")).toBeDefined();
  expect(
    screen.queryByRole("button", { name: "Export spreadsheet (.xlsx)" }),
  ).toBeNull();
});
