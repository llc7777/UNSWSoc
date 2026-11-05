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
 * Runs a credential request for as long as the component is mounted: it starts on mount, starts again when `deps`
 * change or restart() is called (cancelling the one before), and is cancelled on unmount.
 *
 * Options are read when they're needed, so a component can pass new functions on every render without starting a
 * new request; only `deps` and restart() do that.
 */
export function useCredentialRequest<Request, Answer>(
  options: UseCredentialRequestOptions<Request, Answer>,
  deps: readonly unknown[] = [],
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
    // Only a new attempt or new deps start a new request; options are read through `latest`
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [attempt, ...deps]);

  const restart = useCallback(() => setAttempt((count) => count + 1), []);
  const checkNow = useCallback(() => running.current?.checkNow(), []);

  return { state, restart, checkNow };
}
