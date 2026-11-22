"use client";

import { Button } from "@/components/shared/Button";
import { Dialog, DialogClose } from "@/components/shared/Dialog";
import { ApiError, apiFetch } from "@/lib/api";
import type { EventResponse } from "@/lib/types";
import { eventsPath } from "./useSocietyEvents";

/** Drops the student out of the event and frees their place. Resolves to the event with its new count. */
export async function cancelRegistration(societyId: string, eventId: string) {
  const response = await apiFetch(
    `${eventsPath(societyId)}/${encodeURIComponent(eventId)}/registration/cancel`,
    { method: "POST" },
  );
  return (await response.json()) as EventResponse;
}

export function cancelRegistrationProblem(error: unknown) {
  if (error instanceof ApiError && error.code === "EVENT_CLOSED")
    return "The event has started, so your registration can't be cancelled now.";
  if (error instanceof ApiError && error.code === "NOT_REGISTERED")
    return "You aren't registered for this event any more.";
  return "Your registration wasn't cancelled. Try again.";
}

/** Asks before cancelling, since the place may be taken by someone else straight away. */
export function CancelRegistrationDialog({
  title,
  open,
  busy,
  onConfirm,
  onClose,
}: {
  title: string;
  open: boolean;
  busy: boolean;
  onConfirm: () => void;
  onClose: () => void;
}) {
  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (!next && !busy) onClose();
      }}
      title={`Cancel your registration for ${title}?`}
      description="Cancelling releases your place, so someone else can take it."
      actions={
        <>
          <DialogClose asChild>
            <Button variant="outline" disabled={busy}>
              Keep registration
            </Button>
          </DialogClose>
          <Button variant="destructive" disabled={busy} onClick={onConfirm}>
            {busy ? "Cancelling…" : "Cancel registration"}
          </Button>
        </>
      }
    />
  );
}
