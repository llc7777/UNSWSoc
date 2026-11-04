"use client";

import { useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { TextAreaField, TextField } from "@/components/shared/InputField";
import { ApiError, apiFetch } from "@/lib/api";
import type { CreateVoteRequest, VoteResponse } from "@/lib/types";

const MAX_OPTIONS = 10;

type Field = "title" | "opensAt" | "closesAt" | "eligibilityCutoff" | "options";
type Errors = Partial<Record<Field, string>>;

// datetime-local gives "2026-11-02T18:00" in the browser's time zone, the backend wants an instant
const toInstant = (value: string) => new Date(value).toISOString();

// The reverse, so an existing vote's times show in the browser's time zone when editing
function toLocalInput(instant: string) {
  const date = new Date(instant);
  const local = new Date(date.getTime() - date.getTimezoneOffset() * 60_000);
  return local.toISOString().slice(0, 16);
}

function check(
  title: string,
  opensAt: string,
  closesAt: string,
  cutoff: string,
  options: string[],
) {
  const errors: Errors = {};
  if (title.trim() === "") errors.title = "Enter the question members vote on.";
  if (opensAt === "") errors.opensAt = "Choose when voting opens.";
  if (closesAt === "") errors.closesAt = "Choose when voting closes.";
  else if (opensAt !== "" && closesAt <= opensAt)
    errors.closesAt = "Voting must close after it opens.";
  if (cutoff === "")
    errors.eligibilityCutoff = "Choose the eligibility cut-off.";
  else if (opensAt !== "" && cutoff > opensAt)
    errors.eligibilityCutoff = "The cut-off must be on or before opening.";
  const labels = options.map((o) => o.trim()).filter((o) => o !== "");
  if (labels.length < 2) errors.options = "Add at least two options.";
  else if (new Set(labels.map((l) => l.toLowerCase())).size !== labels.length)
    errors.options = "Each option must be different.";
  return { errors, labels };
}

function saveProblem(error: unknown) {
  if (error instanceof ApiError && error.code === "SOCIETY_SUSPENDED")
    return "This society is suspended, so votes can't be created or changed until an admin reactivates it.";
  if (error instanceof ApiError && error.status === 409)
    return "Someone has already voted, so this vote can't be changed any more.";
  if (error instanceof ApiError && error.status === 400)
    return "The vote wasn't saved. Check that it closes in the future and the options are different.";
  return "The vote wasn't saved. Try again.";
}

/** Creates a vote, or edits one when `vote` is given, on an executive's Votes page. */
export function VoteForm({
  societyId,
  vote,
  onSaved,
  onCancel,
}: {
  societyId: string;
  vote?: VoteResponse;
  onSaved: (vote: VoteResponse) => void;
  onCancel: () => void;
}) {
  const editing = vote !== undefined;
  const [title, setTitle] = useState(vote?.title ?? "");
  const [description, setDescription] = useState(vote?.description ?? "");
  const [opensAt, setOpensAt] = useState(
    vote ? toLocalInput(vote.opensAt) : "",
  );
  const [closesAt, setClosesAt] = useState(
    vote ? toLocalInput(vote.closesAt) : "",
  );
  const [cutoff, setCutoff] = useState(
    vote ? toLocalInput(vote.eligibilityCutoff) : "",
  );
  const [options, setOptions] = useState(
    vote ? vote.options.map((o) => o.label) : ["", ""],
  );
  const [errors, setErrors] = useState<Errors>({});
  const [problem, setProblem] = useState<string>();
  const [saving, setSaving] = useState(false);

  const setOption = (index: number, value: string) =>
    setOptions((list) => list.map((o, i) => (i === index ? value : o)));

  async function submit(event: FormEvent) {
    event.preventDefault();
    const { errors: found, labels } = check(
      title,
      opensAt,
      closesAt,
      cutoff,
      options,
    );
    setErrors(found);
    setProblem(undefined);
    if (Object.keys(found).length > 0) return;

    const body: CreateVoteRequest = {
      title: title.trim(),
      description: description.trim(),
      opensAt: toInstant(opensAt),
      closesAt: toInstant(closesAt),
      eligibilityCutoff: toInstant(cutoff),
      options: labels,
    };
    setSaving(true);
    try {
      const votes = `/societies/${encodeURIComponent(societyId)}/votes`;
      const response = await apiFetch(
        vote !== undefined
          ? `${votes}/${encodeURIComponent(vote.voteId)}`
          : votes,
        {
          method: vote !== undefined ? "PUT" : "POST",
          headers: { "Content-Type": "application/json" },
          body: JSON.stringify(body),
        },
      );
      onSaved((await response.json()) as VoteResponse);
    } catch (error) {
      setProblem(saveProblem(error));
    } finally {
      setSaving(false);
    }
  }

  return (
    <form
      onSubmit={submit}
      noValidate
      aria-label={editing ? "Edit vote" : "Create a vote"}
      className="flex max-w-3xl flex-col gap-6 rounded-lg border border-border-grey p-6"
    >
      <h2 className="text-title-3">{editing ? "Edit vote" : "New vote"}</h2>
      {problem !== undefined && <AlertBanner variant="error" title={problem} />}
      <TextField
        label="Question"
        placeholder="Who should be president for 2027?"
        maxLength={150}
        value={title}
        error={errors.title}
        onChange={(e) => setTitle(e.target.value)}
      />
      <TextAreaField
        label="Details (optional)"
        maxLength={2000}
        value={description}
        onChange={(e) => setDescription(e.target.value)}
      />
      <div className="grid gap-4 sm:grid-cols-2">
        <TextField
          label="Opens"
          type="datetime-local"
          value={opensAt}
          error={errors.opensAt}
          onChange={(e) => setOpensAt(e.target.value)}
        />
        <TextField
          label="Closes"
          type="datetime-local"
          value={closesAt}
          error={errors.closesAt}
          onChange={(e) => setClosesAt(e.target.value)}
        />
      </div>
      <TextField
        label="Eligibility cut-off"
        type="datetime-local"
        helper="Only students who were members by this time can vote."
        value={cutoff}
        error={errors.eligibilityCutoff}
        onChange={(e) => setCutoff(e.target.value)}
      />
      <fieldset className="flex flex-col gap-3">
        <legend className="mb-2 text-body-emphasised">Options</legend>
        {options.map((option, index) => (
          <div key={index} className="flex items-end gap-3">
            <TextField
              className="flex-1"
              aria-label={`Option ${index + 1}`}
              maxLength={150}
              value={option}
              onChange={(e) => setOption(index, e.target.value)}
            />
            {options.length > 2 && (
              <Button
                type="button"
                variant="outline"
                aria-label={`Remove option ${index + 1}`}
                onClick={() =>
                  setOptions((list) => list.filter((_, i) => i !== index))
                }
              >
                Remove
              </Button>
            )}
          </div>
        ))}
        {errors.options !== undefined && (
          <p className="text-footnote text-red-fail">{errors.options}</p>
        )}
        {options.length < MAX_OPTIONS && (
          <Button
            type="button"
            variant="secondary"
            className="self-start"
            onClick={() => setOptions((list) => [...list, ""])}
          >
            Add option
          </Button>
        )}
      </fieldset>
      <div className="flex gap-3">
        <Button type="submit" disabled={saving}>
          {saving ? "Saving…" : editing ? "Save changes" : "Create vote"}
        </Button>
        <Button type="button" variant="outline" onClick={onCancel}>
          Cancel
        </Button>
      </div>
    </form>
  );
}
