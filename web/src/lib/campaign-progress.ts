import { daysLeft, formatDate } from "./campaigns";

export type StageTone = "done" | "current" | "todo" | "stopped";
export type Stage = { label: string; note: string; tone: StageTone };

type Input = {
  status?: string;
  createdAt?: string;
  endDate?: string;
  /** The beneficiary's identity check (KYC) state, and whether a document was sent. */
  identity?: string;
  identitySent: boolean;
  payouts: { status?: string }[];
};

/** The steps from sending a campaign to paying out, as the beneficiary's dashboard shows them. */
export function campaignProgress(input: Input, today: Date = new Date()): Stage[] {
  const approved = input.status === "ACTIVE" || input.status === "COMPLETED";
  return [
    { label: "Sent for review", note: input.createdAt ? `Sent ${formatDate(input.createdAt)}` : "Sent", tone: "done" },
    identityStage(input.identity, input.identitySent),
    reviewStage(input.status),
    liveStage(input.status, input.endDate, today),
    approved ? payoutStage(input.payouts) : { label: "Payouts", note: "After the campaign is live", tone: "todo" },
  ];
}

function identityStage(identity: string | undefined, sent: boolean): Stage {
  const label = "Identity check";
  if (identity === "VERIFIED") return { label, note: "Checked", tone: "done" };
  if (identity === "REJECTED") return { label, note: "Not accepted: send a new ID document", tone: "stopped" };
  return sent
    ? { label, note: "Waiting for review", tone: "current" }
    : { label, note: "Send your ID document", tone: "current" };
}

function reviewStage(status: string | undefined): Stage {
  const label = "Campaign review";
  if (status === "ACTIVE" || status === "COMPLETED") return { label, note: "Approved", tone: "done" };
  if (status === "REJECTED") return { label, note: "Not approved", tone: "stopped" };
  return { label, note: "Waiting for review", tone: "current" };
}

function liveStage(status: string | undefined, endDate: string | undefined, today: Date): Stage {
  const label = "Live";
  if (status === "COMPLETED") return { label, note: "Goal reached", tone: "done" };
  if (status !== "ACTIVE") return { label, note: "Not yet", tone: "todo" };
  const days = daysLeft(endDate, today);
  if (days !== null && days < 0) return { label, note: `Ended ${formatDate(endDate)}`, tone: "done" };
  const left = days === null ? "" : days === 0 ? " · last day" : ` · ${days === 1 ? "1 day" : `${days} days`} left`;
  return { label, note: `Taking donations${left}`, tone: "current" };
}

function payoutStage(payouts: { status?: string }[]): Stage {
  const label = "Payouts";
  const paid = payouts.filter((payout) => payout.status === "PROCESSED").length;
  const open = payouts.filter((payout) => payout.status === "PENDING" || payout.status === "APPROVED").length;
  if (open > 0) return { label, note: open === 1 ? "1 on its way" : `${open} on their way`, tone: "current" };
  if (paid > 0) return { label, note: paid === 1 ? "1 paid" : `${paid} paid`, tone: "done" };
  return { label, note: "None yet", tone: "todo" };
}
