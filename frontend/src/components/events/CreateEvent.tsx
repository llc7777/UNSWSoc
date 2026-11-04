"use client";

import { useEffect, useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { Dialog } from "@/components/shared/Dialog";
import { SelectField, TextField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { ApiError, apiFetch } from "@/lib/api";
import { localInputToInstant } from "@/lib/dates";
import type {
  EventEligibility,
  EventRequest,
  EventResponse,
  ExecutiveSocietyResponse,
} from "@/lib/types";
import { ELIGIBILITY_LABEL } from "./EventBadge";
import { LoadProblem } from "./LoadProblem";
import { eventsPath } from "./useSocietyEvents";

const MAX_CAPACITY = 10_000;

const ELIGIBILITY_OPTIONS = (
  Object.keys(ELIGIBILITY_LABEL) as EventEligibility[]
).map((value) => ({ value, label: ELIGIBILITY_LABEL[value] }));

type Society =
  | { state: "loading" }
  | { state: "error"; status: number }
  | { state: "ready"; name: string };

type Values = {
  title: string;
  startsAt: string;
  endsAt: string;
  location: string;
  capacity: string;
  eligibility: EventEligibility;
};

type Errors = Partial<Record<keyof Values, string>>;

const EMPTY: Values = {
  title: "",
  startsAt: "",
  endsAt: "",
  location: "",
  capacity: "",
  eligibility: "MEMBERS_ONLY",
};

function check(values: Values) {
  const errors: Errors = {};
  if (values.title.trim() === "") errors.title = "Enter the event title.";
  if (values.startsAt === "")
    errors.startsAt = "Choose when the event starts.";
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
  return errors;
}

function saveProblem(error: unknown) {
  if (error instanceof ApiError && error.status === 403)
    return "You are not an executive of this society. Nothing was changed.";
  if (error instanceof ApiError && error.status === 400)
    return "The event wasn't created. Check that it starts in the future and ends after it starts.";
  return "The event wasn't created. Try again.";
}

/**
 * H18CBANANA-21: an executive creates an event with a title, start and end time, location, capacity and
 * eligibility. Once saved it appears on the society page. Only this society's executives get the form:
 * anyone else sees access denied, and the backend refuses them too.
 */
export function CreateEvent({ societyId }: { societyId: string }) {
  const [society, setSociety] = useState<Society>({ state: "loading" });
  const [values, setValues] = useState<Values>(EMPTY);
  const [errors, setErrors] = useState<Errors>({});
  const [problem, setProblem] = useState<string>();
  const [saving, setSaving] = useState(false);
  const [created, setCreated] = useState<EventResponse>();

  useEffect(() => {
    let cancelled = false;
    apiFetch("/executive/societies")
      .then((r) => r.json() as Promise<ExecutiveSocietyResponse[]>)
      .then((mine) => {
        if (cancelled) return;
        const found = mine.find((s) => s.societyId === societyId);
        setSociety(
          found === undefined
            ? { state: "error", status: 403 }
            : { state: "ready", name: found.name },
        );
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setSociety({
            state: "error",
            status: error instanceof ApiError ? error.status : 0,
          });
      });
    return () => {
      cancelled = true;
    };
  }, [societyId]);

  const set =
    (field: keyof Values) =>
    (e: { target: { value: string } }) =>
      setValues((current) => ({ ...current, [field]: e.target.value }));

  async function submit(e: FormEvent) {
    e.preventDefault();
    const found = check(values);
    setErrors(found);
    setProblem(undefined);
    if (Object.keys(found).length > 0) return;

    const body: EventRequest = {
      title: values.title.trim(),
      location: values.location.trim(),
      startsAt: localInputToInstant(values.startsAt),
      endsAt: localInputToInstant(values.endsAt),
      capacity: Number(values.capacity.trim()),
      eligibility: values.eligibility,
    };
    setSaving(true);
    try {
      const response = await apiFetch(eventsPath(societyId), {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(body),
      });
      setCreated((await response.json()) as EventResponse);
      setValues(EMPTY);
    } catch (error) {
      setProblem(saveProblem(error));
    } finally {
      setSaving(false);
    }
  }

  if (society.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your society</span>
      </div>
    );
  }
  if (society.state === "error") return <LoadProblem status={society.status} />;

  return (
    <>
      <PageHeading
        title="Create event"
        subtitle="Published events appear on the society page."
        back={{
          href: `/my-society/${encodeURIComponent(societyId)}/applications`,
          label: society.name,
        }}
      />

      <form
        onSubmit={submit}
        noValidate
        aria-label="Create event"
        className="flex max-w-4xl flex-col gap-6"
      >
        {problem !== undefined && (
          <AlertBanner variant="error" title={problem} />
        )}
        <div className="grid items-start gap-6 md:grid-cols-2 md:gap-8">
          <div className="flex flex-col gap-6">
            <TextField
              label="Event title"
              placeholder="Robotics Build Night"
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
              placeholder="Ainsworth J17, Room 203"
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
              placeholder="40"
              value={values.capacity}
              error={errors.capacity}
              onChange={set("capacity")}
            />
            <SelectField
              label="Eligibility"
              options={ELIGIBILITY_OPTIONS}
              value={values.eligibility}
              onChange={set("eligibility")}
            />
            <Button type="submit" className="self-start" disabled={saving}>
              {saving ? "Creating…" : "Create event"}
            </Button>
          </div>
        </div>
      </form>

      <Dialog
        open={created !== undefined}
        onOpenChange={(open) => {
          if (!open) setCreated(undefined);
        }}
        title="Event created"
        description={
          created === undefined
            ? undefined
            : `${created.title} now appears on the ${society.name} page.`
        }
        actions={
          <>
            <Button variant="outline" onClick={() => setCreated(undefined)}>
              Create another
            </Button>
            <Button href={`/societies/${encodeURIComponent(societyId)}`}>
              View society page
            </Button>
          </>
        }
      />
    </>
  );
}
