"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { FilterChip } from "@/components/shared/FilterChip";
import { SearchField } from "@/components/shared/InputField";
import { SocietyCard } from "@/components/shared/SocietyCard";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { apiFetch } from "@/lib/api";
import { categories, categoryLabel, categoryLabels } from "@/lib/categories";
import type {
  PageResponse,
  SocietyCategory,
  SocietySummaryResponse,
} from "@/lib/types";

// Cards per page: a full 3 x 4 grid on desktop
export const PAGE_SIZE = 12;

// Wait this long after the last keystroke before searching
export const SEARCH_DELAY_MS = 300;

// Result of one request, tagged with the query it answers so stale results never show
type Load =
  | {
      query: string;
      state: "ready";
      results: PageResponse<SocietySummaryResponse>;
    }
  | { query: string; state: "error" };

/**
 * Society directory: search by name, filter by category and page through approved societies.
 * GET /societies (H18CBANANA-9)
 */
export function SocietyDirectory() {
  const [searchInput, setSearchInput] = useState("");
  const [search, setSearch] = useState("");
  const [category, setCategory] = useState<SocietyCategory | null>(null);
  const [page, setPage] = useState(0);
  const [load, setLoad] = useState<Load>();

  // Only search once typing pauses, and start again from the first page
  useEffect(() => {
    const timer = setTimeout(() => {
      setSearch(searchInput.trim());
      setPage(0);
    }, SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [searchInput]);

  const params = new URLSearchParams({
    page: String(page),
    size: String(PAGE_SIZE),
  });
  if (search !== "") params.set("search", search);
  if (category !== null) params.set("category", category);
  const query = params.toString();

  useEffect(() => {
    let cancelled = false;
    apiFetch(`/societies?${query}`)
      .then(
        (response) =>
          response.json() as Promise<PageResponse<SocietySummaryResponse>>,
      )
      .then((results) => {
        if (!cancelled) setLoad({ query, state: "ready", results });
      })
      .catch(() => {
        if (!cancelled) setLoad({ query, state: "error" });
      });
    return () => {
      cancelled = true;
    };
  }, [query]);

  function chooseCategory(next: SocietyCategory | null) {
    setCategory(next);
    setPage(0);
  }

  // Results for an older query are treated as still loading
  const current = load?.query === query ? load : undefined;

  return (
    <div className="flex flex-col gap-6">
      <SearchField
        label="Search societies"
        placeholder="Search by name"
        value={searchInput}
        onChange={(event) => setSearchInput(event.target.value)}
      />

      <div
        role="group"
        aria-label="Filter by category"
        className="flex flex-wrap gap-2"
      >
        <FilterChip
          selected={category === null}
          onClick={() => chooseCategory(null)}
        >
          All
        </FilterChip>
        {categories.map((option) => (
          <FilterChip
            key={option}
            selected={category === option}
            onClick={() => chooseCategory(option)}
          >
            {categoryLabels[option]}
          </FilterChip>
        ))}
      </div>

      {current === undefined && (
        <div className="flex justify-center py-16">
          <StatusIcon variant="loading" className="size-14" />
          <span className="sr-only">Loading societies</span>
        </div>
      )}

      {current?.state === "error" && (
        <AlertBanner
          variant="error"
          title="We couldn't load societies. Refresh the page to try again."
        />
      )}

      {current?.state === "ready" &&
        (current.results.totalElements === 0 ? (
          <div className="flex flex-col items-center gap-3 rounded-lg bg-grey-background px-8 py-12 text-center">
            <StatusIcon variant="info" className="size-14" />
            <h2 className="text-title-3">No societies found</h2>
            <p className="text-body text-secondary-text">
              Try a different search or category.
            </p>
          </div>
        ) : (
          <>
            <p className="text-subheadline text-secondary-text">
              {current.results.totalElements}{" "}
              {current.results.totalElements === 1 ? "society" : "societies"}
            </p>
            <ul className="grid grid-cols-1 gap-6 md:grid-cols-2 lg:grid-cols-3">
              {current.results.content.map((society) => (
                <li key={society.id} className="flex">
                  <SocietyCard
                    className="w-full"
                    name={society.name}
                    category={categoryLabel(society.category)}
                    description={society.description}
                    href={`/societies/${society.id}`}
                  />
                </li>
              ))}
            </ul>
            {current.results.totalPages > 1 && (
              <nav
                aria-label="Pages"
                className="flex items-center justify-between"
              >
                <Button
                  variant="outline"
                  disabled={page === 0}
                  onClick={() => setPage(page - 1)}
                >
                  Previous
                </Button>
                <span className="text-subheadline">
                  Page {page + 1} of {current.results.totalPages}
                </span>
                <Button
                  variant="outline"
                  disabled={page >= current.results.totalPages - 1}
                  onClick={() => setPage(page + 1)}
                >
                  Next
                </Button>
              </nav>
            )}
          </>
        ))}
    </div>
  );
}
