import { clsx, type ClassValue } from "clsx";
import { extendTailwindMerge } from "tailwind-merge";

// Combines Tailwind classes. Skips falsy values, and when two classes clash
// (e.g. bg-charcoal and bg-red-fail), keeps the last one so className overrides work.
const twMerge = extendTailwindMerge({
  extend: {
    theme: {
      text: [
        "display",
        "title-1",
        "title-2",
        "title-3",
        "headline",
        "body",
        "body-emphasised",
        "callout",
        "subheadline",
        "footnote",
        "caption",
      ],
      shadow: ["tile", "dialog"],
    },
    classGroups: {
      "border-w": ["border-strong"],
    },
  },
});

export function cn(...inputs: ClassValue[]) {
  return twMerge(clsx(inputs));
}
