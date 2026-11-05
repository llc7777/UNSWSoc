"use client";

import { useEffect, useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import {
  SelectField,
  TextAreaField,
  TextField,
} from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { RenewalPolicyEditor } from "@/components/membership/RenewalPolicyEditor";
import { ApiError, apiFetch } from "@/lib/api";
import { categories, categoryLabel } from "@/lib/categories";
import { isSocietyLinkUrl } from "@/lib/society-links";
import type {
  SocietyCategory,
  SocietyDetailResponse,
  SocietyLink,
  UpdateSocietyProfileRequest,
} from "@/lib/types";

type Load =
  | { state: "loading"; societyId: string }
  | { state: "error"; societyId: string; message: string }
  | { state: "ready"; societyId: string; society: SocietyDetailResponse };

function errorMessage(error: unknown) {
  if (error instanceof ApiError) {
    if (error.status === 403)
      return "Only an executive of this society can edit its page. Nothing was changed.";
    if (error.status === 404) return "This society could not be found.";
    if (error.status === 401) return "Sign in to manage your society.";
    if (error.status === 400)
      return "Check the description, category and links and try again.";
  }
  return "We couldn't save your society page. Your changes are still here. Try again.";
}

export function EditSocietyProfile({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading", societyId });
  const endpoint = `/executive/societies/${encodeURIComponent(societyId)}/profile`;

  useEffect(() => {
    let cancelled = false;
    apiFetch(endpoint)
      .then((response) => response.json() as Promise<SocietyDetailResponse>)
      .then((society) => {
        if (!cancelled) setLoad({ state: "ready", societyId, society });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({
            state: "error",
            societyId,
            message:
              error instanceof ApiError &&
              [401, 403, 404].includes(error.status)
                ? errorMessage(error)
                : "We couldn't load your society page. Refresh to try again.",
          });
      });
    return () => {
      cancelled = true;
    };
  }, [endpoint, societyId]);

  if (load.societyId !== societyId || load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading your society page</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <>
        <PageHeading
          title="Edit society page"
          back={{ href: "/my-society", label: "My society" }}
        />
        <AlertBanner variant="error" title={load.message} />
      </>
    );
  }

  return (
    <ProfileForm key={societyId} society={load.society} endpoint={endpoint} />
  );
}

type DraftLink = SocietyLink & { key: number };

function ProfileForm({
  society,
  endpoint,
}: {
  society: SocietyDetailResponse;
  endpoint: string;
}) {
  const [description, setDescription] = useState(society.description);
  const [category, setCategory] = useState<SocietyCategory | "">(
    society.category ?? "",
  );
  const [links, setLinks] = useState<DraftLink[]>(() =>
    society.links.map((link, key) => ({ ...link, key })),
  );
  const [nextKey, setNextKey] = useState(society.links.length);
  const [saving, setSaving] = useState(false);
  const [saved, setSaved] = useState(false);
  const [problem, setProblem] = useState<string>();

  function changeLink(key: number, field: keyof SocietyLink, value: string) {
    setLinks((current) =>
      current.map((link) =>
        link.key === key ? { ...link, [field]: value } : link,
      ),
    );
    setSaved(false);
  }

  async function save(event: FormEvent) {
    event.preventDefault();
    setSaved(false);
    const update: UpdateSocietyProfileRequest = {
      description: description.trim(),
      category: category || null,
      links: links.map(({ label, url }) => ({
        label: label.trim(),
        url: url.trim(),
      })),
    };
    if (!update.description || update.description.length > 2000) {
      setProblem("Enter a description of up to 2,000 characters.");
      return;
    }
    if (
      update.links.length > 5 ||
      update.links.some(
        (link) =>
          !link.label ||
          link.label.length > 80 ||
          link.url.length > 2048 ||
          !isSocietyLinkUrl(link.url),
      )
    ) {
      setProblem(
        "Add up to 5 links, each with a label of up to 80 characters and a valid HTTP or HTTPS URL without a username or password.",
      );
      return;
    }
    setProblem(undefined);
    setSaving(true);
    try {
      await apiFetch("/auth/csrf");
      await apiFetch(endpoint, {
        method: "PUT",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify(update),
      });
      setSaved(true);
    } catch (error) {
      setProblem(errorMessage(error));
    } finally {
      setSaving(false);
    }
  }

  return (
    <div className="flex flex-col gap-8">
      <PageHeading
        title={`Edit ${society.name}`}
        subtitle="Keep your society's public page up to date."
        back={{
          href: `/my-society/${encodeURIComponent(society.id)}/applications`,
          label: "Manage society",
        }}
      />
      {saved && (
        <AlertBanner variant="success" title="Society page saved">
          Your changes are now visible on the public society page.{" "}
          <Button
            href={`/societies/${encodeURIComponent(society.id)}`}
            variant="outline"
          >
            View society page
          </Button>
        </AlertBanner>
      )}
      <form onSubmit={save} noValidate className="max-w-2xl">
        <fieldset disabled={saving} className="flex flex-col gap-6">
          <TextAreaField
            label="Description"
            helper="Up to 2,000 characters."
            maxLength={2000}
            rows={6}
            required
            value={description}
            onChange={(event) => {
              setDescription(event.target.value);
              setSaved(false);
            }}
          />
          <SelectField
            label="Category"
            value={category}
            options={[
              { value: "", label: "Uncategorised" },
              ...categories.map((value) => ({
                value,
                label: categoryLabel(value),
              })),
            ]}
            onChange={(event) => {
              setCategory(event.target.value as SocietyCategory | "");
              setSaved(false);
            }}
          />
          <section
            className="flex flex-col gap-4"
            aria-labelledby="society-links-heading"
          >
            <div>
              <h2 id="society-links-heading" className="text-headline">
                Links
              </h2>
              <p className="text-secondary-text">
                Add up to 5 websites or social pages.
              </p>
            </div>
            {links.map((link, index) => (
              <fieldset
                key={link.key}
                className="flex flex-col gap-3 rounded-md border border-border-grey p-4"
              >
                <legend className="px-1 text-body-emphasised">
                  Link {index + 1}
                </legend>
                <TextField
                  label={`Link ${index + 1} label`}
                  maxLength={80}
                  required
                  value={link.label}
                  onChange={(event) =>
                    changeLink(link.key, "label", event.target.value)
                  }
                />
                <TextField
                  label={`Link ${index + 1} URL`}
                  type="url"
                  helper="Use an HTTP or HTTPS address."
                  maxLength={2048}
                  required
                  value={link.url}
                  onChange={(event) =>
                    changeLink(link.key, "url", event.target.value)
                  }
                />
                <Button
                  variant="outline"
                  className="self-start"
                  aria-label={`Remove link ${index + 1}`}
                  onClick={() => {
                    setLinks((current) =>
                      current.filter((item) => item.key !== link.key),
                    );
                    setSaved(false);
                  }}
                >
                  Remove link
                </Button>
              </fieldset>
            ))}
            <Button
              variant="outline"
              className="self-start"
              disabled={links.length >= 5}
              onClick={() => {
                setLinks((current) => [
                  ...current,
                  { key: nextKey, label: "", url: "" },
                ]);
                setNextKey((current) => current + 1);
                setSaved(false);
              }}
            >
              Add link
            </Button>
          </section>
          {problem !== undefined && (
            <AlertBanner variant="error" title={problem} />
          )}
          <div className="flex flex-wrap gap-3">
            <Button type="submit">
              {saving ? "Saving..." : "Save changes"}
            </Button>
            <Button
              href={`/societies/${encodeURIComponent(society.id)}`}
              variant="outline"
            >
              Cancel
            </Button>
          </div>
        </fieldset>
      </form>
      <RenewalPolicyEditor key={society.id} societyId={society.id} />
    </div>
  );
}
