import { expect, test } from "vitest";
import { formatSydneyDate, formatSydneyYear } from "../src/lib/dates";

test.each([
  ["2026-07-01T13:59:59Z", "1 July 2026"],
  ["2026-07-01T14:00:00Z", "2 July 2026"],
  ["2026-01-01T12:59:59Z", "1 Jan 2026"],
  ["2026-01-01T13:00:00Z", "2 Jan 2026"],
])(
  "formats %s using Sydney midnight in standard and daylight time",
  (instant, expected) => {
    expect(formatSydneyDate(instant)).toBe(expected);
  },
);

test("formats the same instant consistently from strings, dates and epoch milliseconds", () => {
  const instant = "2026-10-01T14:30:00Z";
  expect(formatSydneyDate(instant)).toBe("2 Oct 2026");
  expect(formatSydneyDate(new Date(instant))).toBe("2 Oct 2026");
  expect(formatSydneyDate(Date.parse(instant))).toBe("2 Oct 2026");
  expect(formatSydneyDate("2026-10-02T00:30:00+10:00")).toBe("2 Oct 2026");
});

test("keeps the membership end date and year aligned at Sydney New Year", () => {
  const endOfYear = "2026-12-31T12:59:59.999Z";
  const newYear = "2026-12-31T13:00:00Z";
  expect(formatSydneyDate(endOfYear)).toBe("31 Dec 2026");
  expect(formatSydneyYear(endOfYear)).toBe("2026");
  expect(formatSydneyDate(newYear)).toBe("1 Jan 2027");
  expect(formatSydneyYear(newYear)).toBe("2027");
});
