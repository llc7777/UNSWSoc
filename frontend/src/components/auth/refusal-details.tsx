import { StatusBadge } from "@/components/shared/StatusBadge";

// Storyboard 2 (H18CBANANA-5) adds to the refusal panel in SignInFlow.tsx: a title per refusal, what was not
// created, and an icon that separates "your credential was refused" from "we could not check it".
// The message text stays in SignInFlow.tsx's REFUSALS map.

type RefusalDetails = {
  icon: "error" | "warning";
  title: string;
  /** Pills under the panel saying what was NOT created */
  notes: string[];
};

const NO_SESSION = "No session created";
const NO_ACCOUNT = "No account created";

const unverifiable: RefusalDetails = {
  icon: "warning",
  title: "We cannot verify credentials right now",
  notes: [NO_SESSION],
};

const couldNotVerify: RefusalDetails = {
  icon: "error",
  title: "We could not verify this credential",
  notes: [NO_SESSION, NO_ACCOUNT],
};

// Keyed by the backend's RefusalReason codes, like REFUSALS in SignInFlow.tsx
const details: Record<string, RefusalDetails> = {
  CREDENTIAL_EXPIRED: {
    icon: "error",
    title: "Sign-in refused: your credential has expired",
    notes: [NO_SESSION],
  },
  CREDENTIAL_REVOKED: {
    icon: "error",
    title: "Credential revoked",
    notes: [NO_SESSION],
  },
  ISSUER_UNTRUSTED: couldNotVerify,
  CREDENTIAL_INVALID: couldNotVerify,
  STUDENT_ID_MISSING: {
    icon: "warning",
    title: "No student number in your credential",
    notes: [NO_SESSION, NO_ACCOUNT],
  },
  STUDENT_ID_INVALID: {
    icon: "error",
    title: "Student number not recognised",
    notes: [NO_SESSION, NO_ACCOUNT],
  },
  STUDENT_ID_TOO_LONG: {
    icon: "error",
    title: "Student number too long",
    notes: [NO_SESSION, NO_ACCOUNT],
  },
  ACCOUNT_SUSPENDED: {
    icon: "error",
    title: "Account suspended",
    notes: [NO_SESSION],
  },
  REQUEST_TIMED_OUT: {
    icon: "warning",
    title: "Sign-in request expired",
    notes: [NO_SESSION],
  },
  CREDENTIAL_UNVERIFIABLE: unverifiable,
};

/** An unknown code is shown as "cannot verify right now", never as a success. */
export function refusalDetailsFor(code: string | undefined): RefusalDetails {
  return (code !== undefined && details[code]) || unverifiable;
}

export function RefusalNotes({ notes }: { notes: string[] }) {
  return (
    <ul className="flex flex-wrap justify-center gap-2">
      {notes.map((note) => (
        <li key={note}>
          <StatusBadge variant="neutral">{note}</StatusBadge>
        </li>
      ))}
    </ul>
  );
}
