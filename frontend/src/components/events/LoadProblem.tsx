import { StatusPanel } from "@/components/applications/StatusPanel";
import { Button } from "@/components/shared/Button";

/** What an executive events page shows when it couldn't load, by the status the backend answered. */
export function LoadProblem({ status }: { status: number }) {
  if (status === 403) {
    return (
      <StatusPanel
        icon="error"
        title="Access denied (403)"
        action={<Button href="/my-society">Back to my society</Button>}
      >
        You are not an executive of this society. Nothing was changed.
      </StatusPanel>
    );
  }
  if (status === 401) {
    return (
      <StatusPanel
        icon="warning"
        title="Sign in required"
        action={<Button href="/">Sign in</Button>}
      >
        Sign in with your student credential to manage your society.
      </StatusPanel>
    );
  }
  return (
    <StatusPanel icon="error" title="Unable to load your society's events">
      Refresh the page to try again.
    </StatusPanel>
  );
}
