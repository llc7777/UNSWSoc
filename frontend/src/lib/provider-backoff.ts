import { ApiError } from "./api";

/** Back off reads of the same request; allocating a new ceremony is always explicit. */
export function createProviderBackoff() {
  let failures = 0;
  return (unavailable: boolean, error?: unknown) => {
    if (!unavailable) {
      failures = 0;
      return 2_000;
    }
    failures = Math.min(failures + 1, 5);
    const delay = Math.min(30_000, 2_000 * 2 ** (failures - 1));
    const suggested =
      error instanceof ApiError ? error.retryAfterSeconds : undefined;
    return Math.max(
      delay,
      suggested === undefined ? 0 : Math.min(suggested, 86_400) * 1_000,
    );
  };
}
