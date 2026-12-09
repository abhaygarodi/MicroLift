// Presentation rules for campaigns that more than one screen needs.

export const CATEGORIES = ["EDUCATION", "MEDICAL", "EMERGENCY", "ENVIRONMENT"] as const;
export type Category = (typeof CATEGORIES)[number];

const LABELS: Record<Category, string> = {
  EDUCATION: "Education",
  MEDICAL: "Medical",
  EMERGENCY: "Emergency",
  ENVIRONMENT: "Environment",
};

/** Tailwind classes for a category pill, matching the design's colour per category. */
const PILL: Record<Category, string> = {
  EDUCATION: "bg-info-soft text-info-ink",
  MEDICAL: "bg-danger-soft text-danger",
  EMERGENCY: "bg-warn-soft text-warn-ink",
  ENVIRONMENT: "bg-ok-soft text-ok-ink",
};

export function isCategory(value: unknown): value is Category {
  return typeof value === "string" && (CATEGORIES as readonly string[]).includes(value);
}

/** The address of a page of the causes list (counting from 0), in one category or all of them. */
export function causesHref(category: Category | undefined, page: number): string {
  const query = new URLSearchParams();
  if (category) query.set("category", category);
  if (page > 0) query.set("page", String(page));
  const text = query.toString();
  return text ? `/campaigns?${text}` : "/campaigns";
}

export function categoryLabel(value: string | undefined): string {
  return isCategory(value) ? LABELS[value] : "Other";
}

export function categoryPill(value: string | undefined): string {
  return isCategory(value) ? PILL[value] : "bg-line text-muted";
}

const DAY_MS = 24 * 60 * 60 * 1000;

/**
 * Whole days from today until a campaign's end date (an ISO date such as "2027-01-31"),
 * counted in India's time zone, where the campaigns run. Negative once it has ended.
 */
export function daysLeft(endDate: string | undefined, today: Date = new Date()): number | null {
  if (!endDate || !/^\d{4}-\d{2}-\d{2}$/.test(endDate)) return null;
  const todayInIndia = new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(today);
  return Math.round((Date.parse(endDate) - Date.parse(todayInIndia)) / DAY_MS);
}

export function daysLeftLabel(endDate: string | undefined, today?: Date): string {
  const days = daysLeft(endDate, today);
  if (days === null) return "";
  if (days < 0) return "Ended";
  if (days === 0) return "Last day";
  return days === 1 ? "1 day left" : `${days} days left`;
}

const dateFormat = new Intl.DateTimeFormat("en-IN", {
  day: "2-digit",
  month: "short",
  year: "numeric",
  timeZone: "Asia/Kolkata",
});

/**
 * Reads a time the services sent. They keep times in UTC and some send them without a zone
 * ("2026-12-08T05:13:06.98"); read as local time, that would shift by the browser's offset.
 */
export function parseServiceTime(value: string | undefined): number | null {
  if (!value) return null;
  const zoned = /T\d{2}:\d{2}(:\d{2}(\.\d+)?)?$/.test(value) ? `${value}Z` : value;
  const time = Date.parse(zoned);
  return Number.isNaN(time) ? null : time;
}

/** "2026-11-03T10:00:00Z" -> "03 Nov 2026", in India's time zone. */
export function formatDate(value: string | undefined): string {
  const time = parseServiceTime(value);
  return time === null ? "" : dateFormat.format(time);
}

const dateTimeFormat = new Intl.DateTimeFormat("en-IN", {
  day: "2-digit",
  month: "short",
  year: "numeric",
  hour: "2-digit",
  minute: "2-digit",
  timeZone: "Asia/Kolkata",
});

/** "2026-11-03T10:00:00Z" -> "03 Nov 2026, 03:30 pm", in India's time zone. */
export function formatDateTime(value: string | undefined): string {
  const time = parseServiceTime(value);
  return time === null ? "" : dateTimeFormat.format(time);
}

/** Parses the [id] of an address; null for anything that is not a campaign ID. */
export function parseCampaignId(id: string): number | null {
  const value = Number(id);
  return /^\d{1,15}$/.test(id) && Number.isSafeInteger(value) && value > 0 ? value : null;
}

/** Kinds of verification document a beneficiary can add to a campaign. */
export const DOCUMENT_KINDS = {
  ID_PROOF: "Identity proof",
  MEDICAL_REPORT: "Medical report",
  COST_ESTIMATE: "Cost estimate",
  BILL: "Bill or invoice",
  FEE_RECEIPT: "School or college fee notice",
  OTHER: "Other document",
} as const;
export type DocumentKind = keyof typeof DOCUMENT_KINDS;

/** What a stored document type is called on screen; older free-text types are shown tidied. */
export function documentKindLabel(type: string | undefined): string {
  if (!type) return "Document";
  if (type in DOCUMENT_KINDS) return DOCUMENT_KINDS[type as DocumentKind];
  if (type === "VERIFICATION_DOCUMENT") return "Verification document";
  const words = type.replace(/[_-]+/g, " ").trim().toLowerCase();
  return words ? words[0].toUpperCase() + words.slice(1) : "Document";
}
