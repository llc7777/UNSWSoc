import type { ReactNode } from "react";
import {
  StatusIcon,
  type StatusIconVariant,
} from "@/components/shared/StatusIcons";

// Status panel from the README: icon, title, message and an optional button in a grey box
export function StatusPanel({
  icon,
  title,
  children,
  action,
}: {
  icon: StatusIconVariant;
  title: string;
  children: ReactNode;
  action?: ReactNode;
}) {
  return (
    <div className="mx-auto flex w-full max-w-lg flex-col items-center gap-4 rounded-lg bg-grey-background px-8 py-12 text-center">
      <StatusIcon variant={icon} className="size-16" />
      <h2 className="text-title-3">{title}</h2>
      <p className="text-body text-secondary-text">{children}</p>
      {action}
    </div>
  );
}
