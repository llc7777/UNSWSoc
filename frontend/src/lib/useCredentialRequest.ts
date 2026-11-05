"use client";

import { useCallback, useEffect, useRef, useState } from "react";
import {
  runCredentialRequest,
  type CredentialRequest,
  type CredentialRequestOptions,
  type CredentialRequestState,
} from "./credential-request";

export type UseCredentialRequestOptions<Request, Answer> =
  CredentialRequestOptions<Request, Answer> & {
    /** Check at once when the tab becomes visible again, since background tabs throttle timers. */
    checkWhenVisible?: boolean;
  };

/**
 * Runs a credential request for as long as the component is mounted: it starts on mount, starts again when `key`
 * changes or restart() is called (cancelling the one before), and is cancelled on unmount.
 *
 * The functions in `options` (start, read, isFinal, isFinalError, onTick) are always the latest ones, so a component
 * can pass new functions on every render without starting a new request. The timings and flags (intervalMs,
 * checkTimeoutMs, graceMs, checkImmediately, checkWhenVisible) are fixed when a request starts: a change applies to
 * the next request, not the one running.
 */
export function useCredentialRequest<Request, Answer>(
  options: UseCredentialRequestOptions<Request, Answer>,
  key?: string | number,
) {
  const [state, setState] = useState<CredentialRequestState<Request, Answer>>({
    phase: "starting",
  });
  const [attempt, setAttempt] = useState(0);
  const latest = useRef(options);
  const running = useRef<CredentialRequest | null>(null);

  useEffect(() => {
    latest.current = options;
  });

  useEffect(() => {
    const current = latest.current;
    const handle = runCredentialRequest<Request, Answer>(
      {
        ...current,
        start: (signal) => latest.current.start(signal),
        read: (request, signal) => latest.current.read(request, signal),
        isFinal: (answer) => latest.current.isFinal(answer),
        isFinalError: (error) => latest.current.isFinalError?.(error) ?? false,
        onTick: () => latest.current.onTick?.(),
      },
      setState,
    );
    running.current = handle;

    function onVisible() {
      if (document.visibilityState === "visible") handle.checkNow();
    }
    if (current.checkWhenVisible) {
      document.addEventListener("visibilitychange", onVisible);
    }
    return () => {
      handle.cancel();
      running.current = null;
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [attempt, key]);

  // Shows "starting" at once, so the screen being left (and its buttons) is gone before the new request begins
  const restart = useCallback(() => {
    setState({ phase: "starting" });
    setAttempt((count) => count + 1);
  }, []);
  const checkNow = useCallback(() => running.current?.checkNow(), []);

  return { state, restart, checkNow };
}
