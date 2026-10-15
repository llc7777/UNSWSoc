import type { ComponentProps, ReactNode } from "react";
import Link from "next/link";
import { cn } from "@/lib/cn";

// Variants and sizes from the Button component in Figma
export type ButtonVariant = "primary" | "secondary" | "outline" | "destructive";
export type ButtonSize = "default" | "large";

type BaseProps = {
  variant?: ButtonVariant;
  size?: ButtonSize;
  children: ReactNode;
  className?: string;
};

// Without href it accepts normal <button> props (onClick, disabled, type).
// With href it accepts Next.js <Link> props instead.
type ButtonAsButton = BaseProps &
  Omit<ComponentProps<"button">, keyof BaseProps> & { href?: undefined };

type ButtonAsLink = BaseProps &
  Omit<ComponentProps<typeof Link>, keyof BaseProps | "href"> & {
    href: string;
  };

export type ButtonProps = ButtonAsButton | ButtonAsLink;

// Colours, hover colours and border-strong are defined in theme.css
const variantClasses: Record<ButtonVariant, string> = {
  primary: "bg-charcoal text-white hover:bg-charcoal-hover",
  secondary:
    "bg-unsw-yellow text-charcoal border-strong border-charcoal hover:bg-unsw-yellow-hover",
  outline:
    "bg-white text-charcoal border-strong border-charcoal hover:bg-grey-background",
  destructive: "bg-red-fail text-white hover:bg-red-fail-hover",
};

const sizeClasses: Record<ButtonSize, string> = {
  default: "px-4 py-2 text-body-emphasised",
  large: "px-6 py-3 text-headline",
};

// Shared by every variant: pill shape, layout, keyboard focus ring and disabled look
const baseClasses =
  "inline-flex items-center justify-center gap-2 rounded-full whitespace-nowrap transition-colors focus-ring " +
  "disabled:cursor-not-allowed disabled:border disabled:border-border-grey " +
  "disabled:bg-grey-background disabled:text-secondary-text";

// The props left over after pulling out the shared ones, so TypeScript knows which shape it has
type LinkRest = Omit<ButtonAsLink, keyof BaseProps>;
type NativeRest = Omit<ButtonAsButton, keyof BaseProps>;

/**
 * Pill button from the Figma components page.
 * Renders a <button>, or a Next.js <Link> when `href` is given.
 *
 * @example
 * <Button>Join society</Button>
 * <Button variant="outline" href="/societies">Back</Button>
 * <Button variant="destructive" disabled>Revoke</Button>
 */
export function Button({
  variant = "primary",
  size = "default",
  className,
  children,
  ...rest
}: ButtonProps) {
  // If classes clash, cn keeps the later one, so a page's className overrides the defaults
  const classes = cn(
    baseClasses,
    variantClasses[variant],
    sizeClasses[size],
    className,
  );

  if (rest.href !== undefined) {
    return (
      <Link className={classes} {...(rest as LinkRest)}>
        {children}
      </Link>
    );
  }

  // Default to type="button" so it doesn't accidentally submit forms
  const { type = "button", ...buttonRest } = rest as NativeRest;
  return (
    <button type={type} className={classes} {...buttonRest}>
      {children}
    </button>
  );
}
