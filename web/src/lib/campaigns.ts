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

/** "2026-11-03T10:00:00Z" -> "03 Nov 2026". */
export function formatDate(value: string | undefined): string {
  if (!value) return "";
  const time = Date.parse(value);
  return Number.isNaN(time) ? "" : dateFormat.format(time);
}
