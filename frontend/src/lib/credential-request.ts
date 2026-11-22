// The lifecycle every "ask the student's wallet for a credential" flow shares: start a request, check for the answer
// on a timer until it's final or the deadline has passed, and stop cleanly when the page cancels. Each feature
// supplies how to start and read its own request; nothing here knows about sign-in, membership, check-in or votes.

/** Where a credential request is up to. */
export type CredentialRequestState<Request, Answer> =
  | { phase: "starting" }
  | { phase: "start-failed"; error: unknown }
  /** Asking for the answer. answer and lastError are the most recent check's, for pages that show them. */
  | {
      phase: "waiting";
      request: Request;
      deadline: number;
      answer?: Answer;
      lastError?: unknown;
    }
  | { phase: "settled"; request: Request; answer: Answer }
  | { phase: "failed"; request: Request; error: unknown }
  /** The deadline (plus grace) passed without a final answer. lastError says if the last check didn't get through. */
  | { phase: "expired"; request: Request; lastError?: unknown };

export type CredentialRequestOptions<Request, Answer> = {
  /** Creates the request. deadline is the browser time (ms) by which the wallet should have answered. */
  start: (
    signal: AbortSignal,
  ) => Promise<{ request: Request; deadline: number }>;
  /** Asks once for the wallet's answer. A thrown error is retried unless isFinalError says otherwise. */
  read: (request: Request, signal: AbortSignal) => Promise<Answer>;
  /** Whether an answer ends the request (a success or a refusal), rather than "still pending". */
  isFinal: (answer: Answer) => boolean;
  /** Whether a failed check ends the request, rather than being retried. Retried by default. */
  isFinalError?: (error: unknown) => boolean;
  /** Time between checks. A check still running when the next is due is not overlapped: that tick is skipped. */
  intervalMs: number;
  /** Checks abandoned after this long count as failed (and are retried). Unlimited when left out. */
  checkTimeoutMs?: number;
  /** How long past the deadline checks continue, for clock rounding or an answer at the last moment. */
  graceMs?: number;
  /** Check straight away, rather than one interval after the request starts. */
  checkImmediately?: boolean;
  /** Called on every timer tick, for a countdown on screen. */
  onTick?: () => void;
};

export type CredentialRequest = {
  /** Check now, for example when the tab becomes visible again after its timers were throttled. */
  checkNow: () => void;
  /** Stops checking and drops any answer still on its way. Nothing is reported after this. */
  cancel: () => void;
};

export function runCredentialRequest<Request, Answer>(
  options: CredentialRequestOptions<Request, Answer>,
  onChange: (state: CredentialRequestState<Request, Answer>) => void,
): CredentialRequest {
  const controller = new AbortController();
  const grace = options.graceMs ?? 0;
  let waiting: Extract<
    CredentialRequestState<Request, Answer>,
    { phase: "waiting" }
  > | null = null;
  let timer: ReturnType<typeof setInterval> | undefined;
  let busy = false;
  let finished = false;

  function report(state: CredentialRequestState<Request, Answer>) {
    if (!controller.signal.aborted) onChange(state);
  }

  function finish(state: CredentialRequestState<Request, Answer>) {
    finished = true;
    clearInterval(timer);
    report(state);
  }

  async function check() {
    if (finished || busy || waiting === null || controller.signal.aborted) {
      return;
    }
    const current = waiting;
    busy = true;
    // Aborted by cancel() or, with checkTimeoutMs, when this one check takes too long
    const checkController = new AbortController();
    const stopOnCancel = () => checkController.abort(controller.signal.reason);
    controller.signal.addEventListener("abort", stopOnCancel);
    const timeout =
      options.checkTimeoutMs === undefined
        ? undefined
        : setTimeout(
            () =>
              checkController.abort(
                new DOMException("The check timed out", "TimeoutError"),
              ),
            options.checkTimeoutMs,
          );
    const signal = checkController.signal;
    try {
      const answer = await options.read(current.request, signal);
      if (controller.signal.aborted) return;
      // A final answer uses up the request: no more checks, and it can't turn into "expired"
      if (options.isFinal(answer)) {
        finish({ phase: "settled", request: current.request, answer });
        return;
      }
      waiting = { ...current, answer, lastError: undefined };
    } catch (error) {
      if (controller.signal.aborted) return;
      if (options.isFinalError?.(error)) {
        finish({ phase: "failed", request: current.request, error });
        return;
      }
      waiting = { ...current, lastError: error };
    } finally {
      busy = false;
      clearTimeout(timeout);
      controller.signal.removeEventListener("abort", stopOnCancel);
    }
    // Only decided after a check comes back, so a slow last check still gets its answer
    if (Date.now() >= current.deadline + grace) {
      finish({
        phase: "expired",
        request: current.request,
        lastError: waiting.lastError,
      });
      return;
    }
    report(waiting);
  }

  function tick() {
    options.onTick?.();
    void check();
  }

  report({ phase: "starting" });
  options.start(controller.signal).then(
    ({ request, deadline }) => {
      if (controller.signal.aborted) return;
      waiting = { phase: "waiting", request, deadline };
      report(waiting);
      timer = setInterval(tick, options.intervalMs);
      if (options.checkImmediately) void check();
    },
    (error: unknown) => {
      if (controller.signal.aborted) return;
      finished = true;
      report({ phase: "start-failed", error });
    },
  );

  return {
    checkNow: () => void check(),
    cancel: () => {
      finished = true;
      clearInterval(timer);
      controller.abort();
    },
  };
}
