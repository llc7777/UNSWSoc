// The backend reports a session's idle limit in seconds (me.sessionTimeoutSeconds). This is the one
// place that turns it into minutes, so the profile menu, the dashboard note and the expiry dialog
// always agree.

/** Whole minutes in the idle limit (at least 1), or undefined when the backend did not say. */
export function idleMinutes(seconds: number | undefined): number | undefined {
  if (seconds === undefined || seconds <= 0) {
    return undefined;
  }
  return Math.max(1, Math.round(seconds / 60));
}

/** "1 minute", "30 minutes" */
export function minutesLabel(minutes: number) {
  return `${minutes} ${minutes === 1 ? "minute" : "minutes"}`;
}
