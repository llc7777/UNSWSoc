// Browser calls to the backend go through the /api proxy in next.config.ts

export class ApiError extends Error {
  // code is the backend's ApiError.code (for example SESSION_EXPIRED) when the response had one
  constructor(
    readonly status: number,
    readonly code?: string,
    readonly retryAfterSeconds?: number,
  ) {
    super(`Request failed with status ${status}`);
  }
}

/** Sent on window when a signed-in page's request finds that its session has expired. */
export const SESSION_EXPIRED_EVENT = "session-expired";

/** Sent on window when a signed-in page's request finds that the account has been suspended. */
export const ACCOUNT_SUSPENDED_EVENT = "account-suspended";

// When this page last got an answer from the backend. The backend restarts a session's idle clock on
// every request, so this is what a client-side expiry check measures from.
let lastBackendContact = Date.now();

export function lastApiContact() {
  return lastBackendContact;
}

async function errorCode(response: Response) {
  const body: unknown = await response.json().catch(() => undefined);
  return typeof body === "object" &&
    body !== null &&
    "code" in body &&
    typeof body.code === "string"
    ? body.code
    : undefined;
}

// Spring Security puts the CSRF token in this cookie and expects it back in the header
function csrfToken() {
  const match = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]*)/);
  return match ? decodeURIComponent(match[1]) : undefined;
}

/**
 * fetch for backend calls: prefixes /api, sends the session cookie, adds the CSRF header to
 * anything that changes data, and throws ApiError for a non-2xx response.
 *
 * @example
 * const societies = await (await apiFetch("/societies")).json();
 * await apiFetch(`/societies/${id}/applications/${appId}/approve`, { method: "POST" });
 */
export async function apiFetch(path: string, init: RequestInit = {}) {
  const headers = new Headers(init.headers);
  headers.set("Accept", "application/json");
  const method = (init.method ?? "GET").toUpperCase();
  const token = method === "GET" ? undefined : csrfToken();
  if (token !== undefined) {
    headers.set("X-XSRF-TOKEN", token);
  }
  const response = await fetch(`/api${path}`, {
    ...init,
    headers,
    credentials: "same-origin",
  });
  lastBackendContact = Date.now();
  if (!response.ok) {
    const code = await errorCode(response);
    // Not for /auth/*: the sign-in page and the "who am I" check also see a stale cookie once signed out
    if (
      response.status === 401 &&
      code === "SESSION_EXPIRED" &&
      !path.startsWith("/auth/")
    ) {
      window.dispatchEvent(new Event(SESSION_EXPIRED_EVENT));
    }
    // The same /auth/* exemption: a refused sign-in also answers ACCOUNT_SUSPENDED
    if (
      response.status === 401 &&
      code === "ACCOUNT_SUSPENDED" &&
      !path.startsWith("/auth/")
    ) {
      window.dispatchEvent(new Event(ACCOUNT_SUSPENDED_EVENT));
    }
    const retryAfter = response.headers.get("Retry-After");
    const seconds = retryAfter === null ? NaN : Number(retryAfter);
    throw new ApiError(
      response.status,
      code,
      Number.isFinite(seconds) && seconds >= 0
        ? Math.min(seconds, 86_400)
        : undefined,
    );
  }
  return response;
}

/**
 * The backend answered, but not with what the page expects: the body isn't JSON, or doesn't match its type. Kept
 * apart from ApiError (an HTTP error status), so it's never mistaken for a refusal like 403 or 404.
 */
export class ApiResponseError extends Error {
  constructor(readonly path: string) {
    super(`Unexpected response from ${path}`);
  }
}

/**
 * apiFetch for a JSON response that is checked before it is used. Everything apiFetch does still applies (CSRF,
 * session expiry, ApiError for a non-2xx status); a body that isn't JSON or fails `check` throws ApiResponseError.
 *
 * @example
 * const me = await apiJson("/auth/me", isMeResponse);
 */
export async function apiJson<T>(
  path: string,
  check: (body: unknown) => body is T,
  init: RequestInit = {},
): Promise<T> {
  return readJson(await apiFetch(path, init), path, check);
}

/**
 * The checking half of apiJson, for a caller that needs the Response itself too (its headers, or a status it
 * handles before reading the body). A body that isn't JSON or fails `check` throws ApiResponseError.
 */
export async function readJson<T>(
  response: Response,
  path: string,
  check: (body: unknown) => body is T,
): Promise<T> {
  let body: unknown;
  try {
    body = await response.json();
  } catch (error) {
    if (error instanceof SyntaxError) throw new ApiResponseError(path);
    // A body read can fail because the request timed out or the connection dropped.
    // Preserve transport errors so the feature can retry instead of treating them as a final answer.
    throw error;
  }
  if (!check(body)) {
    throw new ApiResponseError(path);
  }
  return body;
}
