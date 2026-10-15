import type { ReactNode } from "react";
import { StatusIcon, type StatusIconVariant } from "@/components/shared/StatusIcons";
import { cn } from "@/lib/cn";

type StatusPanelProps = {
  variant: StatusIconVariant;
  title: string;
  message?: ReactNode;
  /** A large Button; leave out while loading (per the Figma spec). */
  action?: ReactNode;
  className?: string;
};

/**
 * Status Panel from the Figma spec, built from the shared pieces as the README asks:
 * StatusIcon + title + message + large Button in a grey box.
 * e.g. "Checking your credential…", "Credential verified", "Request expired".
 */
export function StatusPanel({ variant, title, message, action, className }: StatusPanelProps) {
  return (
    <section
      role={variant === "error" ? "alert" : "status"}
      className={cn(
        "flex w-full max-w-160 flex-col items-center gap-6 rounded-lg bg-grey-background p-12 text-center",
        className,
      )}
    >
      <StatusIcon variant={variant} />
      <h2 className="text-title-2">{title}</h2>
      {message !== undefined && <p className="text-body text-secondary-text">{message}</p>}
      {action}
    </section>
  );
}
