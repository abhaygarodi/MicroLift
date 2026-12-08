import { randomBytes } from "node:crypto";

/** A unique address on a reserved domain, so tests never email a real person. */
export function uniqueEmail(who: string): string {
  return `e2e.${who}.${Date.now()}.${randomBytes(3).toString("hex")}@example.org`;
}

/** A password for a test account: valid, unique, and of no use anywhere else. */
export function testPassword(): string {
  return `E2e-${randomBytes(9).toString("base64url")}`;
}

/** "YYYY-MM-DD", some days from today in India's time zone, as the campaign form expects. */
export function indiaDate(daysFromToday: number): string {
  const day = new Date(Date.now() + daysFromToday * 24 * 60 * 60 * 1000);
  return new Intl.DateTimeFormat("en-CA", { timeZone: "Asia/Kolkata" }).format(day);
}

export const STORY =
  "Asha's father needs a knee replacement at the civil hospital in Pune. The estimate covers the " +
  "operation, the implant, two weeks of physiotherapy and medicines. The family runs a small tea " +
  "stall and cannot pay it at once.";
