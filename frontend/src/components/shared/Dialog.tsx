"use client";

import * as RadixDialog from "@radix-ui/react-dialog";
import type { ReactNode } from "react";
import { cn } from "@/lib/cn";

export const DialogClose = RadixDialog.Close;

// White box centred on screen, 560px wide (never wider than the screen)
const baseClasses =
  "fixed top-1/2 left-1/2 flex w-[calc(100%-2rem)] max-w-140 -translate-x-1/2 -translate-y-1/2 " +
  "flex-col gap-5 rounded-lg bg-white p-8 shadow-dialog";

type DialogProps = {
  title: ReactNode;
  description?: ReactNode;
  children?: ReactNode;
  actions?: ReactNode;
  trigger?: ReactNode;
  open?: boolean;
  onOpenChange?: (open: boolean) => void;
  className?: string;
};

/**
 * Dialog from Figma: a modal over dimmed screen (Confirm or Reject with reason)
 * Pass a trigger to open it from a button, or control it with open / onOpenChange
 * Escape, clicking the scrim, or a DialogClose button closes it
 *
 * @example
 * <Dialog
 *   trigger={<Button>Approve</Button>}
 *   title="Approve UNSW Hiking Club?"
 *   description="The society becomes Active and publicly listed."
 *   actions={
 *     <>
 *       <DialogClose asChild><Button variant="outline">Cancel</Button></DialogClose>
 *       <Button onClick={approve}>Approve</Button>
 *     </>
 *   }
 * />
 */
export function Dialog({
  title,
  description,
  children,
  actions,
  trigger,
  open,
  onOpenChange,
  className,
}: DialogProps) {
  return (
    <RadixDialog.Root open={open} onOpenChange={onOpenChange}>
      {trigger !== undefined && (
        <RadixDialog.Trigger asChild>{trigger}</RadixDialog.Trigger>
      )}
      <RadixDialog.Portal>
        {/* Scrim: charcoal at 45% over the whole page */}
        <RadixDialog.Overlay className="fixed inset-0 bg-charcoal/45" />
        <RadixDialog.Content className={cn(baseClasses, className)}>
          <RadixDialog.Title className="text-title-3">
            {title}
          </RadixDialog.Title>
          {description !== undefined && (
            <RadixDialog.Description className="text-body text-secondary-text">
              {description}
            </RadixDialog.Description>
          )}
          {children}
          {/* Buttons, right-aligned */}
          {actions !== undefined && (
            <div className="flex justify-end gap-3">{actions}</div>
          )}
        </RadixDialog.Content>
      </RadixDialog.Portal>
    </RadixDialog.Root>
  );
}
