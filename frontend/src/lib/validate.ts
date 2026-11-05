// Small checks for what the backend sent back. A check narrows `unknown` to the expected type, so a response that
// doesn't match is caught at the API boundary instead of failing later somewhere in a page.

export function isObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null;
}

export function isString(value: unknown): value is string {
  return typeof value === "string";
}

/** A string that parses as a date, such as an ISO instant from the backend. */
export function isDateString(value: unknown): value is string {
  return typeof value === "string" && Number.isFinite(Date.parse(value));
}

export function isArrayOf<T>(
  value: unknown,
  item: (element: unknown) => element is T,
): value is T[] {
  return Array.isArray(value) && value.every(item);
}
