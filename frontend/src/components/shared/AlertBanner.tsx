import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

// Types from the Alert Banner component in Figma
export type AlertBannerVariant =
  "success" | "error" | "warning" | "info" | "test-mode";

// Each type: banner border/fill, accent bar colour, title colour
const variantClasses: Record<
  AlertBannerVariant,
  { banner: string; accent: string; title: string }
> = {
  success: {
    banner: "border border-green-success bg-white",
    accent: "bg-green-success",
    title: "text-charcoal",
  },
  error: {
    banner: "border border-red-fail bg-white",
    accent: "bg-red-fail",
    title: "text-charcoal",
  },
  warning: {
    banner: "border border-orange-pending bg-white",
    accent: "bg-orange-pending",
    title: "text-charcoal",
  },
  info: {
    banner: "border border-blue-status bg-white",
    accent: "bg-blue-status",
    title: "text-charcoal",
  },
  "test-mode": {
    banner: "border-2 border-dashed border-orange-pending bg-light-yellow",
    accent: "bg-orange-pending",
    title: "text-orange-pending",
  },
};

// Shared by every type: rounded box with the accent bar on the left
const baseClasses = "flex gap-4 rounded-md px-5 py-4";

type AlertBannerProps = {
  variant: AlertBannerVariant;
  title: ReactNode;
  children?: ReactNode;
  className?: string;
};

/**
 * Alert Banner from Figma: an inline message across a page or card
 * Children are the message under the title
 *
 * @example
 * <AlertBanner variant="success" title="Application submitted">
 *   The executives will review it. Track it on your dashboard.
 * </AlertBanner>
 */
export function AlertBanner({
  variant,
  title,
  children,
  className,
}: AlertBannerProps) {
  const style = variantClasses[variant];
  return (
    // role: errors are announced straight away by screen readers, others politely
    <div
      role={variant === "error" ? "alert" : "status"}
      className={cn(baseClasses, style.banner, className)}
    >
      <span
        aria-hidden="true"
        className={cn(
          "w-1.5 shrink-0 self-stretch rounded-[3px]",
          style.accent,
        )}
      />
      <div className="flex flex-col gap-1">
        <p className={cn("text-body-emphasised", style.title)}>{title}</p>
        {children !== undefined && (
          <p className="text-callout text-secondary-text">{children}</p>
        )}
      </div>
    </div>
  );
}
