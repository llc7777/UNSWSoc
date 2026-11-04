const SYDNEY_TIME_ZONE = "Australia/Sydney";

const dateFormat = new Intl.DateTimeFormat("en-AU", {
  day: "numeric",
  month: "short",
  year: "numeric",
  timeZone: SYDNEY_TIME_ZONE,
});

const yearFormat = new Intl.DateTimeFormat("en-AU", {
  year: "numeric",
  timeZone: SYDNEY_TIME_ZONE,
});

// Inputs represent instants (offset-bearing ISO strings, dates or epoch milliseconds).
export function formatSydneyDate(value: string | Date | number) {
  return dateFormat.format(new Date(value));
}

export function formatSydneyYear(value: string | Date | number) {
  return yearFormat.format(new Date(value));
}

// A datetime-local input gives "2026-11-02T18:00" in the browser's time zone. The backend wants an instant.
export const localInputToInstant = (value: string) =>
  new Date(value).toISOString();

// The reverse, so a saved time shows in the browser's time zone when editing
export function instantToLocalInput(instant: string) {
  const date = new Date(instant);
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
  return local.toISOString().slice(0, 16);
}
