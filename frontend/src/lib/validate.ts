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

/** `check`, or null: for a field the backend sends as null when it has no value. */
export function orNull<T>(
  check: (value: unknown) => value is T,
): (value: unknown) => value is T | null {
  return (value): value is T | null => value === null || check(value);
}

/** One of a fixed set of values, such as a status. */
export function oneOf<const T extends readonly unknown[]>(
  values: T,
): (value: unknown) => value is T[number] {
  return (value): value is T[number] => values.includes(value);
}
