"use client";

import { useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { SelectField, TextField } from "@/components/shared/InputField";
import { instantToLocalInput, localInputToInstant } from "@/lib/dates";
import type {
  EventEligibility,
  EventRequest,
  EventResponse,
} from "@/lib/types";
import { ELIGIBILITY_LABEL } from "./EventBadge";

const MAX_CAPACITY = 10_000;

const ELIGIBILITY_OPTIONS = (
  Object.keys(ELIGIBILITY_LABEL) as EventEligibility[]
).map((value) => ({ value, label: ELIGIBILITY_LABEL[value] }));

type Values = {
  title: string;
  startsAt: string;
  endsAt: string;
  location: string;
  capacity: string;
  eligibility: EventEligibility;
};

type Errors = Partial<Record<keyof Values, string>>;

const students = (count: number) =>
  count === 1 ? "1 student is" : `${count} students are`;

function initialValues(event: EventResponse | undefined): Values {
  return {
    title: event?.title ?? "",
    startsAt: event ? instantToLocalInput(event.startsAt) : "",
    endsAt: event ? instantToLocalInput(event.endsAt) : "",
    location: event?.location ?? "",
    capacity: event ? String(event.capacity) : "",
    eligibility: event?.eligibility ?? "MEMBERS_ONLY",
  };
}

function check(values: Values, registered: number) {
  const errors: Errors = {};
  if (values.title.trim() === "") errors.title = "Enter the event title.";
  if (values.startsAt === "") errors.startsAt = "Choose when the event starts.";
  else if (Date.parse(localInputToInstant(values.startsAt)) <= Date.now())
    errors.startsAt = "The event must start in the future.";
  if (values.endsAt === "") errors.endsAt = "Choose when the event ends.";
  else if (values.startsAt !== "" && values.endsAt <= values.startsAt)
    errors.endsAt = "The event must end after it starts.";
  if (values.location.trim() === "")
    errors.location = "Enter where the event is held.";
  const capacity = Number(values.capacity.trim());
  if (
    !/^\d+$/.test(values.capacity.trim()) ||
    capacity < 1 ||
    capacity > MAX_CAPACITY
  )
    errors.capacity = "Enter a capacity from 1 to 10,000.";
  else if (capacity < registered)
    errors.capacity = `${students(registered)} already registered, so the capacity can't be lower.`;
  return errors;
}

/**
 * H18CBANANA-21: the event form on the Create event and Edit event pages. It checks what it can before
 * sending; `onSubmit` sends the request and returns a message to show if the backend refused it.
 */
export function EventForm({
  event,
  label,
  submitLabel,
  busyLabel,
  onSubmit,
}: {
  event?: EventResponse;
  label: string;
  submitLabel: string;
  busyLabel: string;
  onSubmit: (body: EventRequest) => Promise<string | undefined>;
}) {
  const [values, setValues] = useState<Values>(() => initialValues(event));
  const [errors, setErrors] = useState<Errors>({});
  const [problem, setProblem] = useState<string>();
  const [saving, setSaving] = useState(false);
  const registered = event?.registeredCount ?? 0;

  const set = (field: keyof Values) => (e: { target: { value: string } }) =>
    setValues((current) => ({ ...current, [field]: e.target.value }));

  async function submit(e: FormEvent) {
    e.preventDefault();
    const found = check(values, registered);
    setErrors(found);
    setProblem(undefined);
    if (Object.keys(found).length > 0) return;

    setSaving(true);
    const refused = await onSubmit({
      title: values.title.trim(),
      location: values.location.trim(),
      startsAt: localInputToInstant(values.startsAt),
      endsAt: localInputToInstant(values.endsAt),
      capacity: Number(values.capacity.trim()),
      eligibility: values.eligibility,
    });
    setProblem(refused);
    setSaving(false);
  }

  return (
    <form
      onSubmit={submit}
      noValidate
      aria-label={label}
      className="flex max-w-4xl flex-col gap-6"
    >
      {problem !== undefined && <AlertBanner variant="error" title={problem} />}
      <div className="grid items-start gap-6 md:grid-cols-2 md:gap-8">
        <div className="flex flex-col gap-6">
          <TextField
            label="Event title"
            placeholder="e.g. Robotics Build Night"
            maxLength={150}
            value={values.title}
            error={errors.title}
            onChange={set("title")}
          />
          <TextField
            label="Date and time"
            type="datetime-local"
            value={values.startsAt}
            error={errors.startsAt}
            onChange={set("startsAt")}
          />
          <TextField
            label="Ends"
            type="datetime-local"
            value={values.endsAt}
            error={errors.endsAt}
            onChange={set("endsAt")}
          />
          <TextField
            label="Location"
            placeholder="e.g. Ainsworth J17, Room 203"
            maxLength={200}
            value={values.location}
            error={errors.location}
            onChange={set("location")}
          />
        </div>
        <div className="flex flex-col gap-6">
          <TextField
            label="Capacity"
            type="number"
            inputMode="numeric"
            min={1}
            max={MAX_CAPACITY}
            placeholder="e.g. 40"
            helper={
              registered > 0
                ? `${students(registered)} already registered.`
                : undefined
            }
            value={values.capacity}
            error={errors.capacity}
            onChange={set("capacity")}
          />
          <SelectField
            label="Eligibility"
            options={ELIGIBILITY_OPTIONS}
            helper={
              event?.eligibility === "ALL_STUDENTS" &&
              values.eligibility === "MEMBERS_ONLY" &&
              registered > 0
                ? "This can't be saved if any registered student isn't an active member."
                : undefined
            }
            value={values.eligibility}
            onChange={set("eligibility")}
          />
          <Button type="submit" className="self-start" disabled={saving}>
            {saving ? busyLabel : submitLabel}
          </Button>
        </div>
      </div>
    </form>
  );
}
