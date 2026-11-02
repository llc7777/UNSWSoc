"use client";

import { useEffect, useState } from "react";
import { AlertBanner } from "@/components/shared/AlertBanner";
import { Button } from "@/components/shared/Button";
import { DetailRow } from "@/components/shared/DetailRow";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { PageHeading } from "@/components/shared/PageHeading";
import { StatusBadge } from "@/components/shared/StatusBadge";
import { StatusIcon } from "@/components/shared/StatusIcons";
import { TextTile } from "@/components/shared/TextTile";
import { ApiError, apiFetch } from "@/lib/api";
import { categoryLabel } from "@/lib/categories";
import { isSocietyLinkUrl } from "@/lib/society-links";
import type {
  ApplicationResponse,
  MyMembershipResponse,
  SocietyDetailResponse,
} from "@/lib/types";

type Load =
  | { state: "loading" }
  | { state: "error"; message: string }
  | { state: "ready"; society: SocietyDetailResponse };

const back = { href: "/societies", label: "All societies" };

function loadErrorMessage(error: unknown) {
  if (error instanceof ApiError && error.status === 404) {
    return "This society doesn't exist or isn't open to new members.";
  }
  return "We couldn't load this society. Refresh the page to try again.";
}

function applyErrorMessage(error: unknown) {
  if (error instanceof ApiError && error.status === 409) {
    return "You already have a pending application or an active membership for this society.";
  }
  if (error instanceof ApiError && error.status === 404) {
    return "This society isn't open to new members.";
  }
  if (error instanceof ApiError && error.status === 403) {
    return "Your account can't apply to societies right now.";
  }
  return "We couldn't send your application. Try again.";
}

function formatDate(iso: string) {
  return new Date(iso).toLocaleDateString("en-AU", {
    day: "numeric",
    month: "short",
    year: "numeric",
    timeZone: "Australia/Sydney",
  });
}

/** This student's latest application to the society, if any. */
function latestFor(applications: ApplicationResponse[], societyId: string) {
  return applications
    .filter((application) => application.societyId === societyId)
    .sort((a, b) => b.appliedAt.localeCompare(a.appliedAt))[0];
}

async function loadMyApplications() {
  const response = await apiFetch("/me/applications");
  return (await response.json()) as ApplicationResponse[];
}

async function loadMyMemberships() {
  const response = await apiFetch("/me/memberships");
  return (await response.json()) as MyMembershipResponse[];
}

type MembershipState =
  | "active"
  | "pending"
  | "expired"
  | "revoked"
  | "rejected"
  | "none";

/** An active membership comes first, then a pending application, then a past membership or rejection. */
function membershipState(
  latest: ApplicationResponse | undefined,
  membership: MyMembershipResponse | undefined,
): MembershipState {
  if (membership?.status === "ACTIVE") return "active";
  if (latest?.status === "PENDING") return "pending";
  if (membership?.status === "EXPIRED") return "expired";
  if (membership?.status === "REVOKED") return "revoked";
  if (latest?.status === "REJECTED") return "rejected";
  return "none";
}

/**
 * One society's public page: description, category and executives, no member data,
 * and the Apply to join panel (Storyboard 3).
 * GET /societies/{id} (H18CBANANA-9), POST /societies/{id}/applications (H18CBANANA-10)
 */
export function SocietyDetail({ societyId }: { societyId: string }) {
  const [load, setLoad] = useState<Load>({ state: "loading" });
  const [applications, setApplications] = useState<
    ApplicationResponse[] | null
  >(null);
  const [memberships, setMemberships] = useState<
    MyMembershipResponse[] | null
  >(null);
  const [applying, setApplying] = useState(false);
  const [applyError, setApplyError] = useState<string>();
  const [submitted, setSubmitted] = useState(false);

  useEffect(() => {
    let cancelled = false;
    apiFetch(`/societies/${encodeURIComponent(societyId)}`)
      .then((response) => response.json() as Promise<SocietyDetailResponse>)
      .then((society) => {
        if (!cancelled) setLoad({ state: "ready", society });
      })
      .catch((error: unknown) => {
        if (!cancelled)
          setLoad({ state: "error", message: loadErrorMessage(error) });
      });
    // If this fails the Apply button stays available; the backend still refuses duplicates
    loadMyApplications()
      .then((mine) => {
        if (!cancelled) setApplications(mine);
      })
      .catch(() => {
        if (!cancelled) setApplications([]);
      });
    loadMyMemberships()
      .then((mine) => {
        if (!cancelled) setMemberships(mine);
      })
      .catch(() => {
        if (!cancelled) setMemberships([]);
      });
    return () => {
      cancelled = true;
    };
  }, [societyId]);

  async function apply() {
    setApplying(true);
    setApplyError(undefined);
    try {
      const response = await apiFetch(
        `/societies/${encodeURIComponent(societyId)}/applications`,
        { method: "POST" },
      );
      const created = (await response.json()) as ApplicationResponse;
      setApplications((current) => [...(current ?? []), created]);
      setSubmitted(true);
    } catch (error) {
      setApplyError(applyErrorMessage(error));
      loadMyApplications()
        .then(setApplications)
        .catch(() => undefined);
      loadMyMemberships()
        .then(setMemberships)
        .catch(() => undefined);
    } finally {
      setApplying(false);
    }
  }

  if (load.state === "loading") {
    return (
      <div className="flex justify-center py-16">
        <StatusIcon variant="loading" className="size-14" />
        <span className="sr-only">Loading society</span>
      </div>
    );
  }

  if (load.state === "error") {
    return (
      <>
        <PageHeading title="Society" back={back} />
        <AlertBanner variant="error" title={load.message} />
      </>
    );
  }

  const { society } = load;
  const links = society.links.filter((link) => isSocietyLinkUrl(link.url));
  const latest =
    applications === null ? undefined : latestFor(applications, society.id);
  const membership = memberships?.find(
    (found) => found.societyId === society.id,
  );

  return (
    <>
      <div className="flex flex-wrap items-start justify-between gap-4">
        <PageHeading
          title={society.name}
          subtitle={`${categoryLabel(society.category)} · Active society`}
          back={back}
        />
        {/* Only APPROVED societies have a public page, so this is always Active */}
        <StatusBadge variant="active" />
      </div>

      <div className="grid items-start gap-8 md:grid-cols-[minmax(0,1fr)_minmax(0,20rem)]">
        <div className="flex flex-col gap-4">
          <TextTile title="About" subtitle={categoryLabel(society.category)}>
            <p className="whitespace-pre-line">{society.description}</p>
          </TextTile>

          {links.length > 0 && (
            <TextTile title="Links">
              <ul className="flex flex-col gap-2">
                {links.map((link, index) => (
                  <li key={`${link.url}-${index}`}>
                    <a
                      href={link.url}
                      target="_blank"
                      rel="noopener noreferrer"
                      className="break-words underline focus-ring"
                    >
                      {link.label}
                    </a>
                  </li>
                ))}
              </ul>
            </TextTile>
          )}

          {society.executives.length === 0 ? (
            <p className="text-secondary-text">No executives listed yet.</p>
          ) : (
            <div className="flex flex-col gap-2">
              {society.executives.map((executive) => (
                <DetailRow
                  key={`${executive.title}-${executive.displayName}`}
                  variant="role"
                  label={executive.title}
                  value={executive.displayName}
                />
              ))}
            </div>
          )}
        </div>

        <div className="flex flex-col gap-4">
          <Membership
            latest={latest}
            membership={membership}
            ready={applications !== null && memberships !== null}
            applying={applying}
            onApply={apply}
          />
          {applyError !== undefined && (
            <AlertBanner variant="error" title={applyError} />
          )}
          <AlertBanner variant="info" title="Member list is private">
            No members&apos; personal data is shown on society pages.
          </AlertBanner>
        </div>
      </div>

      <Dialog
        open={submitted}
        onOpenChange={setSubmitted}
        title="Application submitted"
        description={`Your application to ${society.name} is Pending. Track its status on your dashboard.`}
        actions={
          <>
            <DialogClose asChild>
              <Button variant="outline">Close</Button>
            </DialogClose>
            <Button href="/dashboard">View my applications</Button>
          </>
        }
      />
    </>
  );
}

// H18CBANANA-10 and H18CBANANA-52: the student's real membership status, and Apply to join when allowed
function Membership({
  latest,
  membership,
  ready,
  applying,
  onApply,
}: {
  latest: ApplicationResponse | undefined;
  membership: MyMembershipResponse | undefined;
  ready: boolean;
  applying: boolean;
  onApply: () => void;
}) {
  const state = membershipState(latest, membership);
  const blocked = state === "active" || state === "pending";

  return (
    <TextTile title="Membership">
      <div className="flex flex-col items-start gap-3">
        {state === "active" && membership !== undefined && (
          <>
            <p>
              {membership.expiresAt === null
                ? "You are a member of this society."
                : `You are a member of this society until ${formatDate(membership.expiresAt)}.`}
            </p>
            <StatusBadge variant="active">Member</StatusBadge>
          </>
        )}
        {state === "pending" && latest !== undefined && (
          <>
            <p>
              You applied on {formatDate(latest.appliedAt)}. You cannot apply
              again while it is pending.
            </p>
            <StatusBadge variant="pending">Application pending</StatusBadge>
          </>
        )}
        {state === "expired" && membership !== undefined && (
          <>
            <p>
              {membership.expiresAt === null
                ? "Your membership has expired."
                : `Your membership expired on ${formatDate(membership.expiresAt)}.`}{" "}
              Apply again to renew it.
            </p>
            <StatusBadge variant="expired" />
          </>
        )}
        {state === "revoked" && (
          <>
            <p>
              Your membership was revoked by the society&apos;s executives. You
              can apply again.
            </p>
            <StatusBadge variant="revoked" />
          </>
        )}
        {state === "rejected" && (
          <p>Your last application was not approved. You can apply again.</p>
        )}
        {state === "none" && (
          <p>
            Open to all current UNSW students. Executives will review your
            application.
          </p>
        )}
        <Button onClick={onApply} disabled={!ready || blocked || applying}>
          {applying
            ? "Applying..."
            : state === "expired"
              ? "Apply to renew"
              : "Apply to join"}
        </Button>
      </div>
    </TextTile>
  );
}
