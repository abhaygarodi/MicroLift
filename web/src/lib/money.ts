// Money crosses the API as whole paise (amountMinor), never as floating-point rupees.
// These helpers are the only place that converts between the two.

export const PAISE_PER_RUPEE = 100;

/** The donation limits the donation service enforces (microlift.donations.*-minor). */
export const MIN_DONATION_PAISE = 10 * PAISE_PER_RUPEE;
export const MAX_DONATION_PAISE = 500_000 * PAISE_PER_RUPEE;

const wholeRupees = new Intl.NumberFormat("en-IN", {
  style: "currency",
  currency: "INR",
  maximumFractionDigits: 0,
});

const withPaise = new Intl.NumberFormat("en-IN", {
  style: "currency",
  currency: "INR",
  minimumFractionDigits: 2,
  maximumFractionDigits: 2,
});

/**
 * Formats paise as Indian rupees with Indian digit grouping: 19200000 -> "₹1,92,000".
 * Paise are shown only when the amount has them, so "₹500" but "₹11.80".
 */
export function formatPaise(paise: number | null | undefined): string {
  const value = Number.isFinite(paise) ? (paise as number) : 0;
  const format = value % PAISE_PER_RUPEE === 0 ? wholeRupees : withPaise;
  return format.format(value / PAISE_PER_RUPEE);
}

/**
 * Converts a rupee amount typed by a person ("500", "1,000", "99.50") into whole paise.
 * Returns null when the text is not a positive amount with at most two decimals.
 */
export function rupeesToPaise(text: string): number | null {
  const cleaned = text.replace(/[,\s₹]/g, "");
  if (!/^\d+(\.\d{1,2})?$/.test(cleaned)) return null;
  const [whole, fraction = ""] = cleaned.split(".");
  const paise = Number(whole) * PAISE_PER_RUPEE + Number(fraction.padEnd(2, "0"));
  return Number.isSafeInteger(paise) && paise > 0 ? paise : null;
}

/** How far a campaign is towards its goal, 0 to 100, for progress bars. */
export function percentRaised(raisedPaise: number | undefined, goalPaise: number | undefined): number {
  if (!goalPaise || goalPaise <= 0 || !raisedPaise || raisedPaise <= 0) return 0;
  return Math.min(100, Math.floor((raisedPaise / goalPaise) * 100));
}
