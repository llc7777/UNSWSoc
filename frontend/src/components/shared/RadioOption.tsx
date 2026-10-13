import type { ComponentProps, ReactNode } from "react";
import { cn } from "@/lib/cn";

// Shared by both states: rounded row with the radio on the left
const baseClasses =
  "flex cursor-pointer items-center gap-3 rounded-md px-4 py-3 transition-colors " +
  "bg-grey-background text-body has-checked:bg-light-yellow has-checked:text-body-emphasised";

type RadioOptionProps = Omit<ComponentProps<"input">, "type"> & {
  children: ReactNode;
};

/**
 * Radio Option from Figma: a single-choice row, used by the test-mode outcome simulator
 * Give every option in a group the same name; the browser handles selection and arrow keys.
 *
 * @example
 * <RadioOption name="outcome" value="valid" checked={outcome === "valid"} onChange={() => setOutcome("valid")}>
 *   Valid credential
 * </RadioOption>
 * <RadioOption name="outcome" value="expired" checked={outcome === "expired"} onChange={() => setOutcome("expired")}>
 *   Expired credential
 * </RadioOption>
 */
export function RadioOption({
  children,
  className,
  ...rest
}: RadioOptionProps) {
  return (
    // clicking anywhere on the row selects the radio
    <label className={cn(baseClasses, className)}>
      <input
        type="radio"
        className="focus-ring size-5 shrink-0 accent-charcoal"
        {...rest}
      />
      {children}
    </label>
  );
}
