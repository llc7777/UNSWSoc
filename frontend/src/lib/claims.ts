// Plain-language names for the credential claims the portal asks wallets for.
// The backend decides which claims each action requests; these are only labels.
const CLAIM_LABELS: Record<string, string> = {
  enrolled: "Current enrolment status",
  student_id: "Student identifier",
  institution_id: "Institution",
  membership_id: "Membership reference",
  society_id: "Society reference",
  member: "Current membership status",
};

/** A readable name for a claim, falling back to the claim name in sentence case. */
export function claimLabel(claim: string) {
  if (CLAIM_LABELS[claim] !== undefined) {
    return CLAIM_LABELS[claim];
  }
  const words = claim
    .replace(/[_.-]+/g, " ")
    .replace(/([a-z])([A-Z])/g, "$1 $2")
    .toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}
