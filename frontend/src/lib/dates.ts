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
