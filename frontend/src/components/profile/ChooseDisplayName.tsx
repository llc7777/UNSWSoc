"use client";

import { useState, type FormEvent } from "react";
import { Button } from "@/components/shared/Button";
import { TextField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { ApiError, apiFetch } from "@/lib/api";
import { useAuth } from "@/lib/auth";

// Must start with a visible letter; combining marks are only allowed after one
const NAME_PATTERN = /^\p{L}[\p{L}\p{M} .'-]*$/u;
// Hangul fillers are Unicode letters but render as nothing, so a name of them looks blank to executives
const INVISIBLE_LETTERS = /[\u115F\u1160\u3164\uFFA0]/u;

/** The same rules as User.changeDisplayName, so most mistakes show before saving. The backend still checks. */
export function displayNameError(name: string) {
  const cleaned = name.trim().replace(/\s+/g, " ");
  if (cleaned.length < 2 || cleaned.length > 50) {
    return "Use 2 to 50 characters.";
  }
  if (!NAME_PATTERN.test(cleaned) || INVISIBLE_LETTERS.test(cleaned)) {
    return "Use letters, spaces, hyphens, apostrophes or full stops only. No numbers.";
  }
  if (cleaned.toLowerCase() === "unsw student") {
    return "Choose a name other than UNSW student.";
  }
  return undefined;
}

/**
 * Shown instead of any signed-in page until the student picks the name executives see
 * in place of their student number (H18CBANANA-53).
 */
export function ChooseDisplayName() {
  const { refresh } = useAuth();
  const [name, setName] = useState("");
  const [error, setError] = useState<string>();
  const [saving, setSaving] = useState(false);

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const invalid = displayNameError(name);
    if (invalid !== undefined) {
      setError(invalid);
      return;
    }
    setSaving(true);
    setError(undefined);
    try {
      await apiFetch("/me/display-name", {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({ displayName: name }),
      });
    } catch (failure) {
      setError(
        failure instanceof ApiError && failure.status === 400
          ? "That name can't be used. Use letters, spaces, hyphens, apostrophes or full stops only."
          : "We couldn't save your name. Try again.",
      );
      setSaving(false);
      return;
    }
    // The shell shows the page once me no longer needs a name. refresh() doesn't throw, so a failed
    // reload has to be checked here, or the button would stay on "Saving..." with nothing to say why.
    const status = await refresh();
    setSaving(false);
    if (status === "unavailable") {
      setError(
        "Your name was saved, but we couldn't load your account. Try again.",
      );
    }
  }

  return (
    <main className="mx-auto flex w-full max-w-xl flex-col gap-6 px-8 py-16">
      <PageHeading
        title="Choose your display name"
        subtitle="Society executives see this name on your applications and memberships, instead of your student number."
      />
      <form
        onSubmit={save}
        noValidate
        className="flex w-full flex-col items-start gap-4"
      >
        <TextField
          label="Display name"
          helper="For example, Alex N. You can use letters, spaces, hyphens, apostrophes and full stops."
          error={error}
          value={name}
          onChange={(event) => setName(event.target.value)}
          maxLength={50}
          autoComplete="name"
          className="w-full"
        />
        <Button type="submit" disabled={saving}>
          {saving ? "Saving..." : "Save and continue"}
        </Button>
      </form>
    </main>
  );
}
