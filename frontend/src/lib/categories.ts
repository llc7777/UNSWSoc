import type { SocietyCategory } from "@/lib/types";

// Display names for society categories, based on Arc's club categories
export const categoryLabels: Record<SocietyCategory, string> = {
  FACULTY: "Faculty & careers",
  CULTURAL: "Cultural",
  FAITH: "Faith",
  SPECIAL_INTEREST: "Special interest",
  SOCIAL_JUSTICE: "Social justice",
  SPORT: "Sport",
};

// Order of the category filter chips on /societies
export const categories = Object.keys(categoryLabels) as SocietyCategory[];

/** Label for a society's category, older societies may not have one yet. */
export function categoryLabel(category: SocietyCategory | null) {
  return category === null ? "Uncategorised" : categoryLabels[category];
}
