import { afterEach, beforeEach, expect, test, vi } from "vitest";
import { ApiError, ApiResponseError, apiJson } from "../src/lib/api";
import {
  isArrayOf,
  isDateString,
  isObject,
  isString,
  oneOf,
  orNull,
} from "../src/lib/validate";

type Society = { id: string; name: string };
const isSociety = (value: unknown): value is Society =>
  isObject(value) && isString(value.id) && isString(value.name);

const fetchMock = vi.fn<typeof fetch>();

beforeEach(() => {
  vi.stubGlobal("fetch", fetchMock);
});

afterEach(() => {
  fetchMock.mockReset();
  vi.unstubAllGlobals();
});

const respond = (body: string, status = 200) =>
  fetchMock.mockResolvedValue(
    new Response(body, {
      status,
      headers: { "Content-Type": "application/json" },
    }),
  );

test("a response that matches its check is returned as is", async () => {
  respond(JSON.stringify({ id: "s-1", name: "Chess Society" }));

  await expect(apiJson("/societies/s-1", isSociety)).resolves.toEqual({
    id: "s-1",
    name: "Chess Society",
  });
});

test("a response that doesn't match is a controlled ApiResponseError", async () => {
  respond(JSON.stringify({ id: 42 }));

  const error = await apiJson("/societies/s-1", isSociety).catch(
    (e: unknown) => e,
  );

  expect(error).toBeInstanceOf(ApiResponseError);
  expect((error as ApiResponseError).path).toBe("/societies/s-1");
});

test("a body that isn't JSON is the same controlled error", async () => {
  respond("<html>Bad gateway</html>");

  await expect(apiJson("/societies/s-1", isSociety)).rejects.toBeInstanceOf(
    ApiResponseError,
  );
});

test("an HTTP error is still an ApiError, checked before the body", async () => {
  respond(JSON.stringify({ status: 404, code: "NOT_FOUND" }), 404);

  const error = await apiJson("/societies/s-1", isSociety).catch(
    (e: unknown) => e,
  );

  expect(error).toBeInstanceOf(ApiError);
  expect((error as ApiError).status).toBe(404);
});

test("the shared checks", () => {
  expect(isObject({})).toBe(true);
  expect(isObject(null)).toBe(false);
  expect(isDateString("2026-11-05T01:00:00Z")).toBe(true);
  expect(isDateString("not a date")).toBe(false);
  expect(isArrayOf(["a", "b"], isString)).toBe(true);
  expect(isArrayOf(["a", 1], isString)).toBe(false);
  expect(isArrayOf("ab", isString)).toBe(false);
  expect(orNull(isString)(null)).toBe(true);
  expect(orNull(isString)(undefined)).toBe(false);
  expect(oneOf(["ACTIVE", "EXPIRED"])("ACTIVE")).toBe(true);
  expect(oneOf(["ACTIVE", "EXPIRED"])("PENDING")).toBe(false);
});
