// Browser calls to the backend go through the /api proxy in next.config.ts

export class ApiError extends Error {
  constructor(readonly status: number) {
    super(`Request failed with status ${status}`);
  }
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
  if (!response.ok) {
    throw new ApiError(response.status);
  }
  return response;
}
