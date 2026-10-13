import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

const baseClasses =
  "focus-ring flex items-center gap-2 px-4 py-3 transition-colors";

type PageTabProps = ComponentProps<"button"> & {
  selected?: boolean;
  count?: number;
};

/**
 * Page Tab from Figma: a tab inside a page
 * Selected has a thick charcoal underline and default is grey with a thin line
 * Pass count to show a small yellow number next to the label.
 *
 * @example
 * <div className="flex items-end">
 *   <PageTab selected={tab === "applications"} count={3} onClick={() => setTab("applications")}>
 *     Applications
 *   </PageTab>
 *   <PageTab selected={tab === "members"} onClick={() => setTab("members")}>
 *     Members
 *   </PageTab>
 * </div>
 */
export function PageTab({
  selected = false,
  count,
  className,
  children,
  type = "button",
  ...rest
}: PageTabProps) {
  return (
    <button
      type={type}
      // aria-pressed: tells screen readers which tab is currently on
      aria-pressed={selected}
      className={cn(
        baseClasses,
        selected
          ? "border-b-3 border-charcoal text-body-emphasised text-charcoal"
          : "border-b border-border-grey text-body text-secondary-text hover:text-charcoal",
        className,
      )}
      {...rest}
    >
      {children}
      {count !== undefined && (
        <span className="rounded-full bg-light-yellow px-2 text-caption text-charcoal">
          {count}
        </span>
      )}
    </button>
  );
}
