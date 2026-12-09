/**
 * Where to go after signing in. Only paths on this site are accepted, so a link such as
 * /login?next=https://evil.example cannot send someone elsewhere.
 */
export function safeNextPath(value: unknown, fallback = "/dashboard"): string {
  if (typeof value !== "string" || value.length === 0 || value.length > 512) return fallback;
  if (!value.startsWith("/") || value.startsWith("//") || value.startsWith("/\\")) return fallback;
  if ([...value].some((character) => character.charCodeAt(0) < 0x20)) return fallback;
  return value;
}

/** The first value of a search parameter, which Next gives as a string, an array or nothing. */
export function firstParam(value: string | string[] | undefined): string | undefined {
  return Array.isArray(value) ? value[0] : value;
}

/** A page number from the address (counting from 0); anything else means the first page. */
export function pageParam(value: string | undefined): number {
  if (!value || !/^\d{1,6}$/.test(value)) return 0;
  return Number(value);
}
