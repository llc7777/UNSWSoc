import { afterEach, beforeEach, expect, test, vi } from "vitest";
import {
  act,
  cleanup,
  fireEvent,
  render,
  screen,
} from "@testing-library/react";
import { useCredentialRequest } from "../src/lib/useCredentialRequest";

type Request = { requestId: string };
type Answer = { status: "PENDING" | "VERIFIED" };

beforeEach(() => {
  vi.useFakeTimers();
});

afterEach(() => {
  cleanup();
  vi.useRealTimers();
});

function Probe({
  start,
  read,
  societyId = "s-1",
  checkWhenVisible,
  rendered,
}: {
  start: (
    signal: AbortSignal,
  ) => Promise<{ request: Request; deadline: number }>;
  read: (request: Request, signal: AbortSignal) => Promise<Answer>;
  societyId?: string;
  checkWhenVisible?: boolean;
  rendered?: string[];
}) {
  // New functions on every render, as a component would usually write them
  const { state, restart } = useCredentialRequest<Request, Answer>(
    {
      start: (signal) => start(signal),
      read: (request, signal) => read(request, signal),
      isFinal: (answer) => answer.status !== "PENDING",
      intervalMs: 1000,
      checkWhenVisible,
    },
    societyId,
  );
  rendered?.push(state.phase);
  return (
    <>
      <p>{state.phase}</p>
      <button onClick={restart}>Restart</button>
    </>
  );
}

const starter = () =>
  vi.fn(async () => ({
    request: { requestId: "req-1" },
    deadline: Date.now() + 60_000,
  }));

const flush = () => act(() => vi.advanceTimersByTimeAsync(0));

test("starts on mount and shows each stage until the answer", async () => {
  const start = starter();
  const read = vi
    .fn<(request: Request) => Promise<Answer>>()
    .mockResolvedValueOnce({ status: "PENDING" })
    .mockResolvedValueOnce({ status: "VERIFIED" });
  render(<Probe start={start} read={read} />);

  await flush();
  expect(screen.getByText("waiting")).toBeDefined();
  await act(() => vi.advanceTimersByTimeAsync(2000));
  expect(screen.getByText("settled")).toBeDefined();
  expect(start).toHaveBeenCalledTimes(1);
});

test("re-rendering with new functions doesn't start a new request", async () => {
  const start = starter();
  const read = vi.fn(async (): Promise<Answer> => ({ status: "PENDING" }));
  const { rerender } = render(<Probe start={start} read={read} />);
  await flush();

  rerender(<Probe start={start} read={read} />);
  rerender(<Probe start={start} read={read} />);
  await flush();

  expect(start).toHaveBeenCalledTimes(1);
});

test("restart shows starting at once, before the new request begins", async () => {
  const start = starter();
  const read = vi.fn(async (): Promise<Answer> => ({ status: "VERIFIED" }));
  const rendered: string[] = [];
  render(<Probe start={start} read={read} rendered={rendered} />);
  await act(() => vi.advanceTimersByTimeAsync(1000));
  expect(screen.getByText("settled")).toBeDefined();
  rendered.length = 0;

  fireEvent.click(screen.getByRole("button", { name: "Restart" }));

  // The very first render after the click is already "starting": the screen being left never shows again
  expect(rendered[0]).toBe("starting");
  expect(rendered).not.toContain("settled");
});

test("restart cancels the request and starts a new one", async () => {
  const signals: AbortSignal[] = [];
  const start = vi.fn(async (signal: AbortSignal) => {
    signals.push(signal);
    return { request: { requestId: "req" }, deadline: Date.now() + 60_000 };
  });
  const read = vi.fn(
    (_request: Request, signal: AbortSignal) =>
      new Promise<Answer>(() => signals.push(signal)),
  );
  render(<Probe start={start} read={read} />);
  await act(() => vi.advanceTimersByTimeAsync(1000));

  fireEvent.click(screen.getByRole("button", { name: "Restart" }));
  await flush();

  expect(start).toHaveBeenCalledTimes(2);
  // The first start and its running check were cancelled
  expect(signals[0].aborted).toBe(true);
  expect(signals[1].aborted).toBe(true);
});

test("a new key starts a new request", async () => {
  const start = starter();
  const read = vi.fn(async (): Promise<Answer> => ({ status: "PENDING" }));
  const { rerender } = render(
    <Probe start={start} read={read} societyId="s-1" />,
  );
  await flush();

  rerender(<Probe start={start} read={read} societyId="s-2" />);
  await flush();

  expect(start).toHaveBeenCalledTimes(2);
});

test("unmounting stops all checking", async () => {
  const start = starter();
  const read = vi.fn(async (): Promise<Answer> => ({ status: "PENDING" }));
  const { unmount } = render(<Probe start={start} read={read} />);
  await act(() => vi.advanceTimersByTimeAsync(2000));
  const checks = read.mock.calls.length;

  unmount();
  await vi.advanceTimersByTimeAsync(10_000);

  expect(read).toHaveBeenCalledTimes(checks);
});

test("with checkWhenVisible, coming back to the tab checks at once", async () => {
  const start = starter();
  const read = vi.fn(async (): Promise<Answer> => ({ status: "VERIFIED" }));
  render(<Probe start={start} read={read} checkWhenVisible />);
  await flush();
  expect(read).not.toHaveBeenCalled();

  Object.defineProperty(document, "visibilityState", {
    configurable: true,
    get: () => "visible",
  });
  document.dispatchEvent(new Event("visibilitychange"));
  await flush();

  expect(read).toHaveBeenCalledTimes(1);
  expect(screen.getByText("settled")).toBeDefined();
});
