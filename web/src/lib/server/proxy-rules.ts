// Which API calls the browser may make through this site, and which headers pass.
// Pure functions so the rules can be tested without a server.

/** The API version the browser's calls are passed to; other versions are not reachable. */
const VERSION = "v1";

/** API areas the browser may reach, as the segment after /api/v1/. */
const ALLOWED_AREAS = new Set(["auth", "admin", "campaigns", "donations", "payouts", "media", "reconciliation"]);

/**
 * Endpoints the browser must never call directly: their answers carry tokens, which only this
 * server may hold (it puts them in httpOnly cookies), or they are meant for other servers.
 * Matched against the path after /api/v1/.
 */
const BLOCKED = [/^auth\/login$/, /^auth\/register$/, /^auth\/refresh$/, /^auth\/logout$/, /^webhooks(\/|$)/];

/** The path after /api/, e.g. "v1/campaigns/12", or null if the browser may not call it. */
export function allowedApiPath(segments: readonly string[]): string | null {
  if (segments.length < 2 || segments[0] !== VERSION) return null;
  if (segments.some((segment) => segment === "" || segment === "." || segment === ".." || segment.includes("\\"))) {
    return null;
  }
  const [, area, ...rest] = segments;
  if (!ALLOWED_AREAS.has(area)) return null;
  if (BLOCKED.some((rule) => rule.test([area, ...rest].join("/")))) return null;
  return segments.map((segment) => encodeURIComponent(segment)).join("/");
}

/** Request headers copied from the browser to the API. Cookies and Authorization never are. */
const FORWARDED_REQUEST_HEADERS = ["accept", "accept-language", "content-type", "idempotency-key"];

export function forwardRequestHeaders(incoming: Headers): Headers {
  const outgoing = new Headers();
  for (const name of FORWARDED_REQUEST_HEADERS) {
    const value = incoming.get(name);
    if (value) outgoing.set(name, value);
  }
  return outgoing;
}

const ADDRESS = /^[0-9a-f.:]{2,45}$/i;

/**
 * The browser's address, for the gateway's per-address limits on sign-in and anonymous calls.
 * X-Forwarded-For lists addresses, each proxy adding the one it saw at the end. Only the last
 * `trustedHops` entries were added by our own proxies (the load balancer, or Next's server when
 * nothing is in front); anything before them was typed by the client and is ignored.
 */
export function clientAddress(forwardedFor: string | null, trustedHops: number): string | undefined {
  if (!forwardedFor || trustedHops < 1) return undefined;
  const entries = forwardedFor
    .split(",")
    .map((entry) => entry.trim())
    .filter(Boolean);
  const candidate = entries[entries.length - trustedHops];
  if (!candidate) return undefined;
  const address = candidate.replace(/^::ffff:(?=\d+\.\d+\.\d+\.\d+$)/i, "");
  return ADDRESS.test(address) ? address : undefined;
}

/** Response headers copied from the API back to the browser. */
const FORWARDED_RESPONSE_HEADERS = [
  "content-type",
  "content-disposition",
  "cache-control",
  "location",
  "retry-after",
  "x-request-id",
  "x-total-count",
];

export function forwardResponseHeaders(incoming: Headers): Headers {
  const outgoing = new Headers();
  for (const name of FORWARDED_RESPONSE_HEADERS) {
    const value = incoming.get(name);
    if (value) outgoing.set(name, value);
  }
  return outgoing;
}

const UNSAFE_METHODS = new Set(["POST", "PUT", "PATCH", "DELETE"]);

/**
 * Cross-site request forgery check for calls that change something. Browsers send Origin on
 * such requests; it must be this site. (The session cookies are also SameSite=Lax.)
 */
export function isSameOriginWrite(method: string, origin: string | null, host: string | null): boolean {
  if (!UNSAFE_METHODS.has(method.toUpperCase())) return true;
  if (!origin || !host) return false;
  try {
    return new URL(origin).host === host;
  } catch {
    return false;
  }
}
