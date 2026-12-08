// Words for what administrators see: audit records, reconciliation runs and their findings.
import { campaignStatus, kycStatus } from "./status";

type Shown = { label: string; className: string };

const OK = "bg-ok-soft text-ok-ink";
const WAIT = "bg-warn-soft text-warn-ink";
const BAD = "bg-danger-soft text-danger";
const NEUTRAL = "bg-line text-muted";

const AUDIT_ACTIONS: Record<string, string> = {
  ADMIN_INVITED: "Invited an administrator",
  USER_KYC_REVIEWED: "Reviewed an identity check",
  USER_DELETED: "Deleted an account",
  CAMPAIGN_STATUS_CHANGED: "Changed a campaign's status",
  CAMPAIGN_DELETED: "Deleted a campaign",
  DOCUMENT_LINK_ISSUED: "Opened a private document",
  PAYOUT_REQUESTED: "Prepared a payout",
  PAYOUT_APPROVED: "Approved a payout",
  PAYOUT_PAID: "Recorded a payout as paid",
  PAYOUT_REJECTED: "Rejected a payout",
  RECONCILIATION_STARTED: "Started a reconciliation",
  RECONCILIATION_RUN: "Ran a reconciliation",
};

/** "Reviewed an identity check" for USER_KYC_REVIEWED; unknown actions are shown as they are. */
export function auditActionLabel(action: string | undefined): string {
  if (!action) return "Unknown action";
  return AUDIT_ACTIONS[action] ?? action.toLowerCase().replaceAll("_", " ");
}

/** The outcome an audit record notes, in words: "Verified" rather than VERIFIED. */
export function auditDetail(action: string, detail: string | null): string {
  if (!detail) return "—";
  if (action === "USER_KYC_REVIEWED") return kycStatus(detail).label;
  if (action === "CAMPAIGN_STATUS_CHANGED") return campaignStatus(detail).label;
  return detail;
}

export type AuditEntry = {
  id: number;
  occurredAt: string;
  actorId: number | null;
  actorRoles: string | null;
  action: string;
  targetType: string | null;
  targetId: string | null;
  detail: string | null;
};

export type AuditPage = { items: AuditEntry[]; page: number; totalPages: number; totalItems: number };

const text = (value: unknown): string | null => (typeof value === "string" ? value : null);
const whole = (value: unknown): number | null => (Number.isSafeInteger(value) ? (value as number) : null);

/**
 * The audit endpoint's answer, checked: it is typed only as a map in the API description, so
 * entries that do not have the expected shape are left out rather than trusted.
 */
export function parseAuditPage(body: unknown): AuditPage {
  const empty: AuditPage = { items: [], page: 0, totalPages: 0, totalItems: 0 };
  if (!body || typeof body !== "object") return empty;
  const record = body as Record<string, unknown>;
  const list = Array.isArray(record.items) ? record.items : [];
  const items = list.flatMap((entry): AuditEntry[] => {
    if (!entry || typeof entry !== "object") return [];
    const raw = entry as Record<string, unknown>;
    const id = whole(raw.id);
    const occurredAt = text(raw.occurredAt);
    const action = text(raw.action);
    if (id === null || !occurredAt || !action) return [];
    return [
      {
        id,
        occurredAt,
        action,
        actorId: whole(raw.actorId),
        actorRoles: text(raw.actorRoles),
        targetType: text(raw.targetType),
        targetId: text(raw.targetId),
        detail: text(raw.detail),
      },
    ];
  });
  return {
    items,
    page: whole(record.page) ?? 0,
    totalPages: whole(record.totalPages) ?? 0,
    totalItems: whole(record.totalItems) ?? items.length,
  };
}

/** A page number from the address bar: 0 for anything that is not a whole number from 0 up. */
export function pageParam(value: string | undefined): number {
  if (!value || !/^\d{1,6}$/.test(value)) return 0;
  return Number(value);
}

const RUN: Record<string, Shown> = {
  RUNNING: { label: "Running", className: "bg-info-soft text-info-ink" },
  OK: { label: "Everything adds up", className: OK },
  DISCREPANCIES: { label: "Something does not add up", className: BAD },
  INCOMPLETE: { label: "Could not check everything", className: WAIT },
};

export function runStatus(value: string | undefined): Shown {
  return (value && RUN[value]) || { label: value ? value.toLowerCase() : "unknown", className: NEUTRAL };
}

const FINDINGS: Record<string, string> = {
  TOTAL_MISMATCH: "Campaign total differs from the donations received",
  CAMPAIGN_UNKNOWN: "Donations for a campaign that does not exist",
  EVENTS_NOT_SENT: "Updates waiting too long to be sent",
  PAYOUTS_EXCEED_FUNDS: "Payouts add up to more than the campaign has",
  PROVIDER_MISMATCH: "Razorpay reports something else about a payment",
  CHECK_FAILED: "A comparison could not be made",
};

export function findingLabel(kind: string | undefined): string {
  if (!kind) return "Unknown finding";
  return FINDINGS[kind] ?? kind.toLowerCase().replaceAll("_", " ");
}

/** Approving a campaign makes it public and lets it take money, so its owner must be verified first. */
export function campaignApprovalBlock(identity: string | undefined, documentSent: boolean): string | null {
  if (identity === "VERIFIED") return null;
  if (identity === "REJECTED")
    return "The beneficiary's identity document was not accepted. They need to send a new one.";
  if (!documentSent) return "The beneficiary has not sent an identity document yet.";
  return "Check and accept the beneficiary's identity document first.";
}
