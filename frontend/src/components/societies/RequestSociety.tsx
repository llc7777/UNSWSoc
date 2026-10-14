"use client";

import { useEffect, useState, type FormEvent } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { TextAreaField, TextField } from "@/components/shared/InputField";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { Table } from "@/components/shared/Table";
import { ApiError, apiFetch } from "@/lib/api";
import type { SocietyResponse, SocietyStatus } from "@/lib/types";

const BADGES: Record<
  SocietyStatus,
  "pending" | "approved" | "rejected" | "neutral"
> = {
  PENDING: "pending",
  APPROVED: "approved",
  REJECTED: "rejected",
  SUSPENDED: "neutral",
};

function submitError(error: unknown) {
  if (error instanceof ApiError && error.status === 409) {
    return "A society with this name already exists or is waiting for review.";
  }
  if (error instanceof ApiError && error.status === 400) {
    return "Check the name and description and try again.";
  }
  return "Unable to send your request. Try again.";
}

function formatDate(iso: string) {
  return new Date(iso).toLocaleDateString("en-AU", {
    day: "numeric",
    month: "short",
    year: "numeric",
  });
}

async function loadMine() {
  const response = await apiFetch("/societies/requests/mine");
  return (await response.json()) as SocietyResponse[];
}

/** H18CBANANA-7: a student requests a new society and tracks their requests. */
export function RequestSociety() {
  const [name, setName] = useState("");
  const [description, setDescription] = useState("");
  const [nameError, setNameError] = useState<string>();
  const [error, setError] = useState<string>();
  const [sent, setSent] = useState<SocietyResponse>();
  const [sending, setSending] = useState(false);
  const [requests, setRequests] = useState<SocietyResponse[]>([]);

  useEffect(() => {
    let cancelled = false;
    loadMine()
      .then((mine) => {
        if (!cancelled) {
          setRequests(mine);
        }
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, []);

  async function submit(event: FormEvent) {
    event.preventDefault();
    if (!/[A-Za-z0-9]/.test(name)) {
      setNameError("Enter a society name.");
      return;
    }
    setNameError(undefined);
    setError(undefined);
    setSending(true);
    try {
      await apiFetch("/auth/csrf");
      const response = await apiFetch("/societies/requests", {
        method: "POST",
        headers: { "Content-Type": "application/json" },
        body: JSON.stringify({
          name: name.trim(),
          description: description.trim(),
        }),
      });
      const created = (await response.json()) as SocietyResponse;
      setSent(created);
      setRequests((current) => [created, ...current]);
      setName("");
      setDescription("");
    } catch (failure) {
      setError(submitError(failure));
    } finally {
      setSending(false);
    }
  }

  return (
    <div className="flex flex-col gap-8">
      <PageHeading
        title="Request a new society"
        subtitle="An admin reviews every request before the society is listed."
        back={{ href: "/dashboard", label: "Dashboard" }}
      />
      {sent !== undefined && (
        <AlertBanner variant="success" title={`Request sent for ${sent.name}`}>
          It is pending review. The decision will show below.
        </AlertBanner>
      )}
      <form onSubmit={submit} className="flex max-w-xl flex-col gap-4">
        <TextField
          label="Society name"
          helper="Must be unique across the portal."
          maxLength={100}
          required
          value={name}
          error={nameError}
          onChange={(event) => setName(event.target.value)}
        />
        <TextAreaField
          label="Description"
          helper="What the society is about and who it's for."
          maxLength={2000}
          rows={5}
          required
          value={description}
          onChange={(event) => setDescription(event.target.value)}
        />
        {error !== undefined && <AlertBanner variant="error" title={error} />}
        <Button type="submit" disabled={sending} className="self-start">
          {sending ? "Sending..." : "Send request"}
        </Button>
      </form>
      <section className="flex flex-col gap-4">
        <h2 className="text-headline">Your requests</h2>
        {requests.length === 0 ? (
          <p className="text-subheadline text-secondary-text">
            No requests yet.
          </p>
        ) : (
          <Table
            columns={[
              { header: "Society", className: "w-2/5" },
              { header: "Requested" },
              { header: "Status" },
              { header: "Notes" },
            ]}
            rows={requests.map((society) => ({
              id: society.id,
              cells: [
                society.name,
                formatDate(society.createdAt),
                <StatusBadge key="status" variant={BADGES[society.status]} />,
                society.rejectionReason ?? "",
              ],
            }))}
          />
        )}
      </section>
    </div>
  );
}
