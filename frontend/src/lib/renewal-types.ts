export type RenewalPolicy = {
  enabled: boolean;
  windowDays: number;
  approvalRequired: boolean;
};

export type MembershipRenewal = {
  renewalId: string;
  societyId: string;
  societyName: string;
  memberName: string;
  status:
    | "PENDING_APPROVAL"
    | "APPROVED"
    | "OFFERED"
    | "ISSUED"
    | "REJECTED"
    | "FAILED"
    | "EXPIRED"
    | "UNAVAILABLE";
  requestedAt: string;
  previousExpiry: string | null;
  newExpiry: string | null;
  reasonCode: string | null;
  rejectionReason?: string | null;
  walletUri: string | null;
  offerExpiresAt: string | null;
  simulated: boolean;
};

export type RenewalEligibility = {
  membershipId: string | null;
  societyId: string;
  societyName: string;
  eligible: boolean;
  reasonCode: string | null;
  windowOpensAt: string | null;
  currentExpiry: string | null;
  proposedExpiry: string | null;
  approvalRequired: boolean;
  simulated: boolean;
  renewal: MembershipRenewal | null;
};
