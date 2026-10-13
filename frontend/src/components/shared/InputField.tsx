"use client";

import { useId, type ComponentProps, type ReactNode } from "react";
import { LuChevronDown, LuSearch } from "react-icons/lu";
import { cn } from "@/lib/cn";

type FieldProps = {
  label?: string;
  helper?: string;
  error?: string;
  className?: string;
};

const boxClasses =
  "w-full rounded-md border border-border-grey bg-white px-4 py-3 text-body text-charcoal " +
  "placeholder:text-secondary-text focus:border-blue-status focus:ring-1 focus:ring-blue-status focus:outline-none " +
  "disabled:cursor-not-allowed disabled:bg-grey-background disabled:text-secondary-text";

const errorClasses =
  "border-red-fail ring-1 ring-red-fail focus:border-red-fail focus:ring-red-fail";

// Uses the page's id if given, otherwise makes one, so the label and message link to the input
function useFieldIds(id?: string) {
  const generated = useId();
  const fieldId = id ?? generated;
  return { fieldId, messageId: `${fieldId}-message` };
}

// Label above, input in the middle, helper or error text below
function FieldShell({
  label,
  helper,
  error,
  className,
  fieldId,
  messageId,
  children,
}: FieldProps & { fieldId: string; messageId: string; children: ReactNode }) {
  const message = error ?? helper;
  return (
    <div className={cn("flex flex-col gap-2", className)}>
      {label !== undefined && (
        <label htmlFor={fieldId} className="text-body-emphasised">
          {label}
        </label>
      )}
      {children}
      {message !== undefined && (
        <p
          id={messageId}
          className={cn(
            "text-footnote",
            error !== undefined ? "text-red-fail" : "text-secondary-text",
          )}
        >
          {message}
        </p>
      )}
    </div>
  );
}

// aria props linking the input to its message and marking errors for screen readers
function ariaProps(
  error: string | undefined,
  helper: string | undefined,
  messageId: string,
) {
  return {
    "aria-invalid": error !== undefined ? true : undefined,
    "aria-describedby":
      error !== undefined || helper !== undefined ? messageId : undefined,
  };
}

type TextFieldProps = FieldProps & Omit<ComponentProps<"input">, "className">;

/**
 * Input Field (Type=Text) from Figma: a single-line text input with label and helper or error text.
 *
 * @example
 * <TextField label="Society name" helper="Must be unique across the portal." value={name} onChange={(e) => setName(e.target.value)} />
 * <TextField label="Society name" error="A society with this name already exists." />
 */
export function TextField({
  label,
  helper,
  error,
  className,
  id,
  ...rest
}: TextFieldProps) {
  const { fieldId, messageId } = useFieldIds(id);
  return (
    <FieldShell {...{ label, helper, error, className, fieldId, messageId }}>
      <input
        id={fieldId}
        className={cn(boxClasses, error !== undefined && errorClasses)}
        {...ariaProps(error, helper, messageId)}
        {...rest}
      />
    </FieldShell>
  );
}

type TextAreaFieldProps = FieldProps &
  Omit<ComponentProps<"textarea">, "className">;

/**
 * Input Field (Type=Text area) from Figma: a multi-line text box, 120px tall.
 *
 * @example
 * <TextAreaField label="Description" helper="Up to 500 characters." maxLength={500} />
 */
export function TextAreaField({
  label,
  helper,
  error,
  className,
  id,
  ...rest
}: TextAreaFieldProps) {
  const { fieldId, messageId } = useFieldIds(id);
  return (
    <FieldShell {...{ label, helper, error, className, fieldId, messageId }}>
      <textarea
        id={fieldId}
        className={cn(
          boxClasses,
          "min-h-30 resize-y",
          error !== undefined && errorClasses,
        )}
        {...ariaProps(error, helper, messageId)}
        {...rest}
      />
    </FieldShell>
  );
}

export type SelectOption = { value: string; label: string };

type SelectFieldProps = FieldProps &
  Omit<ComponentProps<"select">, "className" | "children"> & {
    options: SelectOption[];
    placeholder?: string;
  };

/**
 * Input Field (Type=Dropdown) from Figma: a native select with a chevron on the right.
 *
 * @example
 * <SelectField
 *   label="Category"
 *   placeholder="Choose a category"
 *   options={[{ value: "sport", label: "Sport & Outdoors" }]}
 * />
 */
export function SelectField({
  label,
  helper,
  error,
  className,
  id,
  options,
  placeholder,
  ...rest
}: SelectFieldProps) {
  const { fieldId, messageId } = useFieldIds(id);
  return (
    <FieldShell {...{ label, helper, error, className, fieldId, messageId }}>
      <div className="relative">
        <select
          id={fieldId}
          className={cn(
            boxClasses,
            "appearance-none pr-10",
            error !== undefined && errorClasses,
          )}
          {...ariaProps(error, helper, messageId)}
          {...rest}
        >
          {placeholder !== undefined && (
            <option value="" disabled>
              {placeholder}
            </option>
          )}
          {options.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </select>
        <LuChevronDown
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 right-4 size-4 -translate-y-1/2 text-charcoal"
        />
      </div>
    </FieldShell>
  );
}

type SearchFieldProps = FieldProps &
  Omit<ComponentProps<"input">, "className" | "type">;

/**
 * Input Field (Type=Search) from Figma: a search box with a magnifying glass on the left.
 * Without a visible label, pass aria-label so screen readers know what it searches.
 *
 * @example
 * <SearchField label="Search societies" placeholder="Search by name" value={query} onChange={(e) => setQuery(e.target.value)} />
 */
export function SearchField({
  label,
  helper,
  error,
  className,
  id,
  ...rest
}: SearchFieldProps) {
  const { fieldId, messageId } = useFieldIds(id);
  return (
    <FieldShell {...{ label, helper, error, className, fieldId, messageId }}>
      <div className="relative">
        <LuSearch
          aria-hidden="true"
          className="pointer-events-none absolute top-1/2 left-4 size-5 -translate-y-1/2 text-secondary-text"
        />
        <input
          id={fieldId}
          type="search"
          className={cn(
            boxClasses,
            "pl-12",
            error !== undefined && errorClasses,
          )}
          {...ariaProps(error, helper, messageId)}
          {...rest}
        />
      </div>
    </FieldShell>
  );
}
