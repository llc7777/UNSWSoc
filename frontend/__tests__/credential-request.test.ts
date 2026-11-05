import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  runCredentialRequest,
  type CredentialRequestOptions,
  type CredentialRequestState,
} from "../src/lib/credential-request";

type Request = { requestId: string };
type Answer = { status: "PENDING" | "VERIFIED" | "REFUSED" };

const REQUEST: Request = { requestId: "req-1" };
const pending: Answer = { status: "PENDING" };
const verified: Answer = { status: "VERIFIED" };

beforeEach(() => {
  vi.useFakeTimers();
  vi.setSystemTime(new Date("2026-11-05T01:00:00Z"));
});

afterEach(() => {
  vi.useRealTimers();
});

/** Runs a request whose deadline is `deadlineInMs` from now, recording every state it reports. */
function run(
  read: CredentialRequestOptions<Request, Answer>["read"],
  overrides: Partial<CredentialRequestOptions<Request, Answer>> = {},
  deadlineInMs = 10_000,
) {
  const states: CredentialRequestState<Request, Answer>[] = [];
  const handle = runCredentialRequest<Request, Answer>(
    {
      start: async () => ({
        request: REQUEST,
        deadline: Date.now() + deadlineInMs,
      }),
      read,
      isFinal: (answer) => answer.status !== "PENDING",
      intervalMs: 1000,
      ...overrides,
    },
    (state) => states.push(state),
  );
  const last = () => states[states.length - 1];
  return { states, last, handle };
}

test("starts, then checks every interval until a final answer, and stops checking", async () => {
  const read = vi
    .fn<CredentialRequestOptions<Request, Answer>["read"]>()
    .mockResolvedValueOnce(pending)
    .mockResolvedValueOnce(verified);
  const { states, last } = run(read);

  await vi.advanceTimersByTimeAsync(0);
  expect(states.map((s) => s.phase)).toEqual(["starting", "waiting"]);
  // The first check is one interval after starting
  expect(read).not.toHaveBeenCalled();

  await vi.advanceTimersByTimeAsync(2000);
  expect(last()).toEqual({
    phase: "settled",
    request: REQUEST,
    answer: verified,
  });

  await vi.advanceTimersByTimeAsync(5000);
  expect(read).toHaveBeenCalledTimes(2);
});

test("can check straight away instead of after one interval", async () => {
  const read = vi.fn(async () => verified);
  const { last } = run(read, { checkImmediately: true });

  await vi.advanceTimersByTimeAsync(0);

  expect(read).toHaveBeenCalledTimes(1);
  expect(last().phase).toBe("settled");
});

test("a failed check is retried, and the page can see it failed meanwhile", async () => {
  const outage = new Error("offline");
  const read = vi
    .fn<CredentialRequestOptions<Request, Answer>["read"]>()
    .mockRejectedValueOnce(outage)
    .mockResolvedValueOnce(verified);
  const { last } = run(read);

  await vi.advanceTimersByTimeAsync(1000);
  expect(last()).toMatchObject({ phase: "waiting", lastError: outage });

  await vi.advanceTimersByTimeAsync(1000);
  expect(last().phase).toBe("settled");
});

test("an error the feature calls final ends the request without retrying", async () => {
  const refused = new Error("403");
  const read = vi.fn(async () => {
    throw refused;
  });
  const { last } = run(read, { isFinalError: (error) => error === refused });

  await vi.advanceTimersByTimeAsync(5000);

  expect(last()).toEqual({ phase: "failed", request: REQUEST, error: refused });
  expect(read).toHaveBeenCalledTimes(1);
});

test("expires once the deadline plus grace has passed without a final answer", async () => {
  const read = vi.fn(async () => pending);
  const { last } = run(read, { graceMs: 2000 }, 3000);

  // At 4s the deadline (3s) has passed but not the grace (5s): still waiting
  await vi.advanceTimersByTimeAsync(4000);
  expect(last().phase).toBe("waiting");

  await vi.advanceTimersByTimeAsync(1000);
  expect(last()).toEqual({
    phase: "expired",
    request: REQUEST,
    lastError: undefined,
  });
  await vi.advanceTimersByTimeAsync(5000);
  expect(read).toHaveBeenCalledTimes(5);
});

test("a slow check isn't overlapped, and its answer still counts after the deadline", async () => {
  let answer: (value: Answer) => void = () => undefined;
  const read = vi.fn(
    () =>
      new Promise<Answer>((resolve) => {
        answer = resolve;
      }),
  );
  const { last } = run(read, {}, 2000);

  await vi.advanceTimersByTimeAsync(1000);
  // Still running well past the deadline: the ticks in between don't start another check
  await vi.advanceTimersByTimeAsync(5000);
  expect(read).toHaveBeenCalledTimes(1);

  answer(verified);
  await vi.advanceTimersByTimeAsync(0);
  expect(last().phase).toBe("settled");
});

test("a check that takes longer than its timeout is abandoned and retried", async () => {
  const read = vi
    .fn<CredentialRequestOptions<Request, Answer>["read"]>()
    .mockImplementationOnce(
      (_request, signal) =>
        new Promise<Answer>((_resolve, reject) => {
          signal.addEventListener("abort", () => reject(signal.reason));
        }),
    )
    .mockResolvedValueOnce(verified);
  const { last } = run(read, { checkTimeoutMs: 3000 });

  // The first check starts at 1s and hangs; at 3.5s it's still the only one
  await vi.advanceTimersByTimeAsync(3500);
  expect(read).toHaveBeenCalledTimes(1);
  expect(last().phase).toBe("waiting");

  // At 4s it's abandoned, and the tick at 4s checks again
  await vi.advanceTimersByTimeAsync(500);
  expect(read).toHaveBeenCalledTimes(2);
  expect(last().phase).toBe("settled");
});

test("cancelling stops checks, aborts the one running and reports nothing more", async () => {
  let readSignal: AbortSignal | undefined;
  const read = vi.fn(
    (_request: Request, signal: AbortSignal) =>
      new Promise<Answer>(() => {
        readSignal = signal;
      }),
  );
  const { states, handle } = run(read);
  await vi.advanceTimersByTimeAsync(1000);
  const reported = states.length;

  handle.cancel();
  await vi.advanceTimersByTimeAsync(10_000);

  expect(readSignal?.aborted).toBe(true);
  expect(read).toHaveBeenCalledTimes(1);
  expect(states).toHaveLength(reported);
});

test("a request that can't be started says so and never checks", async () => {
  const failure = new Error("unavailable");
  const read = vi.fn(async () => verified);
  const { last } = run(read, {
    start: async () => {
      throw failure;
    },
  });

  await vi.advanceTimersByTimeAsync(5000);

  expect(last()).toEqual({ phase: "start-failed", error: failure });
  expect(read).not.toHaveBeenCalled();
});

test("checkNow checks at once, and every tick is reported for a countdown", async () => {
  const read = vi.fn(async () => pending);
  const onTick = vi.fn();
  const { handle } = run(read, { onTick });
  await vi.advanceTimersByTimeAsync(0);

  handle.checkNow();
  await vi.advanceTimersByTimeAsync(0);
  expect(read).toHaveBeenCalledTimes(1);

  await vi.advanceTimersByTimeAsync(3000);
  expect(onTick).toHaveBeenCalledTimes(3);
});
