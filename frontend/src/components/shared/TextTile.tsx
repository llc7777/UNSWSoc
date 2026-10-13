import type { ComponentProps, ReactNode } from "react";
import { cn } from "@/lib/cn";

// Shared by every size: white tile, charcoal border, rounded corners, soft shadow
const baseClasses =
  "flex flex-col gap-2 rounded-lg border border-charcoal bg-white px-6 py-5 shadow-tile";

type TextTileProps = Omit<ComponentProps<"section">, "title"> & {
  title?: ReactNode;
  subtitle?: ReactNode;
  children?: ReactNode;
  className?: string;
};

/**
 * Text Tile from Figma: a generic content tile for "About", info and summary cards.
 * Small = body only, Medium = title + body, Large = title + subtitle + body.
 *
 * @example
 * <TextTile>Short note</TextTile>
 * <TextTile title="About">Founded in 2015…</TextTile>
 * <TextTile title="Summary" subtitle="Semester 2">…</TextTile>
 */
export function TextTile({
  title,
  subtitle,
  children,
  className,
  ...rest
}: TextTileProps) {
  return (
    <section className={cn(baseClasses, className)} {...rest}>
      {/* Large has a bigger title with a line under it; Medium has a plain title */}
      {title !== undefined &&
        (subtitle !== undefined ? (
          <h3 className="border-b border-charcoal pb-1.5 text-[22px] leading-[28px] font-semibold">
            {title}
          </h3>
        ) : (
          <h3 className="text-body font-semibold">{title}</h3>
        ))}
      {subtitle !== undefined && (
        <p className="text-caption font-normal text-secondary-text">
          {subtitle}
        </p>
      )}
      {children !== undefined && <div className="text-body">{children}</div>}
    </section>
  );
}
