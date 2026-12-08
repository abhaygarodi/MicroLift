// Words and colours for the states the services report.

type Shown = { label: string; className: string };

const OK = "bg-ok-soft text-ok-ink";
const WAIT = "bg-warn-soft text-warn-ink";
const BAD = "bg-danger-soft text-danger";
const NEUTRAL = "bg-line text-muted";

const DONATION: Record<string, Shown> = {
  CAPTURED: { label: "Received", className: OK },
  PENDING: { label: "Not paid", className: NEUTRAL },
  FAILED: { label: "Failed", className: BAD },
  REFUNDED: { label: "Refunded", className: WAIT },
};

const CAMPAIGN: Record<string, Shown> = {
  PENDING: { label: "Waiting for review", className: WAIT },
  ACTIVE: { label: "Live", className: OK },
  COMPLETED: { label: "Goal reached", className: "bg-brand-soft text-brand-dark" },
  REJECTED: { label: "Not approved", className: BAD },
};

const KYC: Record<string, Shown> = {
  PENDING: { label: "Not verified yet", className: WAIT },
  VERIFIED: { label: "Verified", className: OK },
  REJECTED: { label: "Not accepted", className: BAD },
};

const PAYOUT: Record<string, Shown> = {
  PENDING: { label: "Waiting for a second approval", className: WAIT },
  APPROVED: { label: "Approved, transfer on its way", className: "bg-info-soft text-info-ink" },
  PROCESSED: { label: "Paid", className: OK },
  REJECTED: { label: "Not paid", className: BAD },
};

const DOCUMENT: Record<string, Shown> = {
  PENDING: { label: "Waiting for review", className: WAIT },
  VERIFIED: { label: "Checked", className: OK },
  REJECTED: { label: "Not accepted", className: BAD },
};

function lookup(table: Record<string, Shown>, value: string | undefined): Shown {
  return (value && table[value]) || { label: value ? value.toLowerCase() : "unknown", className: NEUTRAL };
}

export const donationStatus = (value: string | undefined) => lookup(DONATION, value);
export const campaignStatus = (value: string | undefined) => lookup(CAMPAIGN, value);
export const kycStatus = (value: string | undefined) => lookup(KYC, value);
export const payoutStatus = (value: string | undefined) => lookup(PAYOUT, value);
export const documentStatus = (value: string | undefined) => lookup(DOCUMENT, value);

/** The identity check as the beneficiary sees it: nothing sent yet is not the same as waiting. */
export function identityState(kyc: string | null | undefined, documentSent: boolean): Shown {
  if ((!kyc || kyc === "PENDING") && !documentSent) return { label: "Not started", className: NEUTRAL };
  if (!kyc || kyc === "PENDING") return { label: "Waiting for review", className: WAIT };
  return lookup(KYC, kyc);
}
