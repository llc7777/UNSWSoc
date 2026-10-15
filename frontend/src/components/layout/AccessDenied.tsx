import { Button } from "@/components/shared/Button";
import { StatusIcon } from "@/components/shared/StatusIcons";

type AccessDeniedProps = {
  backHref?: string;
  backLabel?: string;
};

/**
 * The 403 screen from Storyboard 6 for a page the user's role cannot open: a status panel saying the role
 * cannot do this and that nothing changed. Renders just the panel, so the page keeps its own <main>.
 * A society executive being refused another society's applications is shown by ApplicationsReview itself.
 *
 * @example
 * <AccessDenied />
 * <AccessDenied backHref="/societies" backLabel="Back to societies" />
 */
export function AccessDenied({
  backHref = "/dashboard",
  backLabel = "Back to dashboard",
}: AccessDeniedProps) {
  return (
    <div
      role="alert"
      className="mx-auto flex w-full max-w-lg flex-col items-center gap-4 rounded-lg bg-grey-background px-8 py-12 text-center"
    >
      <StatusIcon variant="error" className="size-16" />
      <h2 className="text-title-3">Access denied (403)</h2>
      <p className="text-subheadline text-secondary-text">
        Your role cannot perform this action. Nothing was changed.
      </p>
      <Button size="large" href={backHref}>
        {backLabel}
      </Button>
    </div>
  );
}
