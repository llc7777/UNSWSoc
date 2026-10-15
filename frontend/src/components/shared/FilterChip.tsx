import type { ComponentProps } from "react";
import { cn } from "@/lib/cn";

// Shared by both states: pill shape, callout text
const baseClasses =
  "focus-ring rounded-full border px-4 py-2 text-callout transition-colors";

type FilterChipProps = ComponentProps<"button"> & {
  selected?: boolean;
};

/**
 * Filter Chip from Figma: a category filter in the society directory
 * Selected is charcoal, default is white with a grey border
 *
 * @example
 * <FilterChip selected={category === "Engineering"} onClick={() => setCategory("Engineering")}>
 *   Engineering
 * </FilterChip>
 */
export function FilterChip({
  selected = false,
  className,
  children,
  type = "button",
  ...rest
}: FilterChipProps) {
  return (
    <button
      type={type}
      // aria-pressed tells screen readers this is a toggle and whether it's on or not
      aria-pressed={selected}
      className={cn(
        baseClasses,
        selected
          ? "border-charcoal bg-charcoal text-white"
          : "border-border-grey bg-white text-charcoal hover:bg-grey-background",
        className,
      )}
      {...rest}
    >
      {children}
    </button>
  );
}
