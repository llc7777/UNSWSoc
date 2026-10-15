import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

export type TableColumn = {
  header: string;
  className?: string;
};

export type TableRow = {
  id: string;
  cells: ReactNode[];
};

type TableProps = {
  columns: TableColumn[];
  rows: TableRow[];
  className?: string;
};

/**
 * Table from Figma (Table Header + Table Rows part): grey header row, white rows with a grey line between.
 * Each row's cells line up with the columns in order. Cells can hold anything,
 * e.g. a StatusBadge or Buttons
 *
 * @example
 * <Table
 *   columns={[{ header: "Society", className: "w-2/5" }, { header: "Applied" }, { header: "Status" }]}
 *   rows={[
 *     { id: "1", cells: ["UNSW Robotics Society", "2 Oct 2026", <StatusBadge key="s" variant="pending" />] },
 *   ]}
 * />
 */
export function Table({ columns, rows, className }: TableProps) {
  return (
    // Scrolls sideways on narrow screens instead of squashing the columns
    <div className={cn("w-full overflow-x-auto", className)}>
      <table className="w-full border-collapse text-left">
        <thead className="bg-grey-background">
          <tr>
            {columns.map((column) => (
              <th
                key={column.header}
                scope="col"
                className={cn(
                  "px-4 py-3 text-subheadline font-normal whitespace-nowrap text-secondary-text sm:px-6",
                  column.className,
                )}
              >
                {column.header}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row) => (
            <tr key={row.id} className="border-b border-border-grey bg-white">
              {row.cells.map((cell, index) => (
                <td
                  key={columns[index]?.header ?? index}
                  className="px-4 py-3 text-body sm:px-6 sm:py-4"
                >
                  {cell}
                </td>
              ))}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}
