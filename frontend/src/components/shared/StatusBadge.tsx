import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

// Statuses from the StatusBadge component in Figma
export type StatusBadgeVariant =
  | "pending"
  | "approved"
  | "active"
  | "verified"
  | "rejected"
  | "expired"
  | "revoked"
  | "info"
  | "required"
  | "simulated"
  | "neutral";

type StatusVariant = { badge: string; dot: string; label: string };

type StatusBadgeProps = {
  variant: StatusBadgeVariant;
  children?: ReactNode;
  className?: string;
};

// Each status: badge colours, dot colour and default label
const variantClasses: Record<StatusBadgeVariant, StatusVariant> = {
  pending: {
    badge: "bg-orange-pending text-white",
    dot: "bg-white",
    label: "Pending",
  },
  approved: {
    badge: "bg-green-success text-white",
    dot: "bg-white",
    label: "Approved",
  },
  active: {
    badge: "bg-green-success text-white",
    dot: "bg-white",
    label: "Active",
  },
  verified: {
    badge: "bg-green-success text-white",
    dot: "bg-white",
    label: "Verified",
  },
  rejected: {
    badge: "bg-red-fail text-white",
    dot: "bg-white",
    label: "Rejected",
  },
  expired: {
    badge: "bg-red-fail text-white",
    dot: "bg-white",
    label: "Expired",
  },
  revoked: {
    badge: "bg-red-fail text-white",
    dot: "bg-white",
    label: "Revoked",
  },
  info: { badge: "bg-blue-status text-white", dot: "bg-white", label: "Info" },
  required: {
    badge: "bg-blue-status text-white",
    dot: "bg-white",
    label: "Required",
  },
  simulated: {
    badge: "bg-light-yellow text-charcoal border-strong border-orange-pending",
    dot: "bg-orange-pending",
    label: "Simulated · test mode",
  },
  neutral: {
    badge: "bg-grey-background text-charcoal border border-border-grey",
    dot: "bg-secondary-text",
    label: "Neutral",
  },
};

// Shared by every variant: pill shape, dot spacing, caption text
const baseClasses =
  "inline-flex items-center gap-1.5 rounded-full px-3 py-1 text-caption whitespace-nowrap";

/**
 * Coloured pill showing a status, with a dot and a label.
 * Pass children to replace the default label.
 *
 * @example
 * <StatusBadge variant="pending" />
 * <StatusBadge variant="approved">Member</StatusBadge>
 */
export function StatusBadge({
  variant,
  children,
  className,
}: StatusBadgeProps) {
  const style = variantClasses[variant];
  return (
    <span className={cn(baseClasses, style.badge, className)}>
      {/* aria-hidden: the dot is decoration, screen readers just read the label */}
      <span
        aria-hidden="true"
        className={cn("size-2 shrink-0 rounded-full", style.dot)}
      />
      {children ?? style.label}
    </span>
  );
}
